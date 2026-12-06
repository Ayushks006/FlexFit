"""
Lightweight local food image classification using ONNX Runtime (CPUExecutionProvider).
Model: onnx-community/swin-finetuned-food101-ONNX (Apache-2.0, INT8 quantized).
"""

import io
import json
import os
import threading
import time
from typing import Any, Dict, List, Optional

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps, UnidentifiedImageError


DEFAULT_MODEL_DIR = os.path.join(
    os.path.dirname(os.path.abspath(__file__)),
    "models",
    "food101-swin-int8",
)

MODEL_DISPLAY_NAME = "onnx-community/swin-finetuned-food101-ONNX (INT8)"

MAX_UPLOAD_BYTES = 5 * 1024 * 1024  # 5 MB
MAX_IMAGE_DIMENSION = 4096
MAX_IMAGE_PIXELS = 16_777_216  # 4096 x 4096
Image.MAX_IMAGE_PIXELS = MAX_IMAGE_PIXELS

ALLOWED_MIME_TYPES = {
    "image/jpeg",
    "image/jpg",
    "image/png",
    "image/webp",
}
ALLOWED_PIL_FORMATS = {"JPEG", "PNG", "WEBP"}

IMAGE_MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
IMAGE_STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)
TARGET_SIZE = (224, 224)


class ImageValidationError(ValueError):
    """Structured image validation error with HTTP status and error code."""

    def __init__(self, message: str, status_code: int = 400, error_code: str = "INVALID_IMAGE"):
        super().__init__(message)
        self.status_code = status_code
        self.error_code = error_code


def classify_confidence(confidence: float) -> str:
    """Provisional confidence band (not a verified accuracy guarantee)."""
    if confidence >= 0.70:
        return "High"
    if confidence >= 0.40:
        return "Medium"
    return "Low"


def detect_magic_format(image_bytes: bytes) -> Optional[str]:
    """Inspect leading magic bytes to identify JPEG, PNG, or WebP."""
    if len(image_bytes) >= 3 and image_bytes[:3] == b"\xff\xd8\xff":
        return "JPEG"
    if len(image_bytes) >= 8 and image_bytes[:8] == b"\x89PNG\r\n\x1a\n":
        return "PNG"
    if len(image_bytes) >= 12 and image_bytes[:4] == b"RIFF" and image_bytes[8:12] == b"WEBP":
        return "WEBP"
    return None


def validate_image_bytes(image_bytes: bytes, content_type: Optional[str] = None) -> Image.Image:
    """Validate size, MIME type, magic bytes, dimensions, and return EXIF-normalized RGB Image."""
    if not image_bytes:
        raise ImageValidationError("Uploaded image is empty.", status_code=400, error_code="EMPTY_IMAGE")

    if len(image_bytes) > MAX_UPLOAD_BYTES:
        raise ImageValidationError(
            f"Image exceeds maximum allowed size of {MAX_UPLOAD_BYTES // (1024 * 1024)} MB.",
            status_code=413,
            error_code="IMAGE_TOO_LARGE",
        )

    if content_type is not None:
        norm_mime = content_type.split(";")[0].strip().lower()
        if norm_mime and norm_mime not in ALLOWED_MIME_TYPES:
            raise ImageValidationError(
                f"Unsupported media type '{norm_mime}'. Only JPEG, PNG, and WebP images are supported.",
                status_code=415,
                error_code="UNSUPPORTED_MEDIA_TYPE",
            )

    magic_fmt = detect_magic_format(image_bytes)
    if magic_fmt is None:
        raise ImageValidationError(
            "Invalid file signature. Only valid JPEG, PNG, and WebP images are accepted.",
            status_code=415,
            error_code="INVALID_MAGIC_BYTES",
        )

    try:
        with Image.open(io.BytesIO(image_bytes)) as img:
            if img.format not in ALLOWED_PIL_FORMATS or img.format != magic_fmt:
                raise ImageValidationError(
                    "Image content does not match a supported JPEG, PNG, or WebP format.",
                    status_code=415,
                    error_code="UNSUPPORTED_IMAGE_FORMAT",
                )
            width, height = img.size
            if width <= 0 or height <= 0:
                raise ImageValidationError("Image has invalid dimensions.", status_code=400, error_code="INVALID_DIMENSIONS")
            if width > MAX_IMAGE_DIMENSION or height > MAX_IMAGE_DIMENSION or (width * height) > MAX_IMAGE_PIXELS:
                raise ImageValidationError(
                    f"Image dimensions ({width}x{height}) exceed maximum allowed ({MAX_IMAGE_DIMENSION}x{MAX_IMAGE_DIMENSION}).",
                    status_code=400,
                    error_code="IMAGE_DIMENSIONS_TOO_LARGE",
                )
            transposed = ImageOps.exif_transpose(img)
            try:
                return transposed.convert("RGB")
            finally:
                if transposed is not img:
                    transposed.close()
    except ImageValidationError:
        raise
    except Image.DecompressionBombError as exc:
        raise ImageValidationError(
            f"Image rejected due to excessive pixel count: {exc}",
            status_code=400,
            error_code="IMAGE_DIMENSIONS_TOO_LARGE",
        ) from exc
    except (UnidentifiedImageError, OSError) as exc:
        raise ImageValidationError(
            f"Invalid or corrupted image data: {exc}",
            status_code=400,
            error_code="CORRUPTED_IMAGE",
        ) from exc


def preprocess_pil_image(rgb: Image.Image) -> np.ndarray:
    """Resize an already-validated RGB Pillow image to 224x224 and return NCHW float32 tensor."""
    resized = rgb.resize(TARGET_SIZE, Image.Resampling.BICUBIC)
    try:
        arr = np.asarray(resized, dtype=np.float32) / 255.0
        normalized = (arr - IMAGE_MEAN) / IMAGE_STD
        chw = np.transpose(normalized, (2, 0, 1))
        return np.expand_dims(chw, axis=0).astype(np.float32)
    finally:
        resized.close()


def preprocess_image(image_bytes: bytes, content_type: Optional[str] = None) -> np.ndarray:
    """Validate image bytes, normalize orientation, resize to 224x224 RGB, and return NCHW float32 tensor."""
    rgb = validate_image_bytes(image_bytes, content_type=content_type)
    try:
        return preprocess_pil_image(rgb)
    finally:
        rgb.close()


def _softmax(logits: np.ndarray) -> np.ndarray:
    shifted = logits - np.max(logits)
    exp = np.exp(shifted)
    return exp / np.sum(exp)


class FoodVisionClassifier:
    """Lazy-loading CPU ONNX food image classifier with graceful missing/error handling."""

    def __init__(self, model_dir: str = DEFAULT_MODEL_DIR, retry_cooldown_seconds: float = 5.0):
        self.model_dir = model_dir
        self.model_path = os.path.join(model_dir, "model_int8.onnx")
        self.config_path = os.path.join(model_dir, "config.json")
        self.retry_cooldown_seconds = max(0.0, retry_cooldown_seconds)
        self._session: Optional[ort.InferenceSession] = None
        self._input_name: Optional[str] = None
        self._id2label: Dict[int, str] = {}
        self._load_lock = threading.Lock()
        self._last_failure_at: Optional[float] = None
        self.load_error: Optional[str] = None
        self.load_time_ms: Optional[float] = None

    def model_files_present(self) -> bool:
        return os.path.isfile(self.model_path) and os.path.isfile(self.config_path)

    def get_health_status(self) -> Dict[str, Any]:
        """Return thread-safe, sanitized model readiness metadata."""
        files_present = self.model_files_present()
        loaded = self._session is not None
        if loaded:
            status = "READY"
        elif not files_present:
            status = "MODEL_MISSING"
        elif self.load_error:
            status = "LOAD_ERROR"
        else:
            status = "LAZY_UNLOADED"
        return {
            "food_vision_model_present": files_present,
            "food_vision_loaded": loaded,
            "food_vision_status": status,
        }

    def close(self) -> None:
        """Release ONNX session and reset cached state on shutdown."""
        with self._load_lock:
            self._session = None
            self._input_name = None
            self._id2label = {}
            self._last_failure_at = None

    def ensure_loaded(self) -> bool:
        """Load ONNX session and label map atomically in a thread-safe manner; return True if ready."""
        if self._session is not None:
            return True

        with self._load_lock:
            if self._session is not None:
                return True

            if not os.path.isfile(self.model_path):
                self.load_error = f"Model file not found: {self.model_path}"
                return False
            if not os.path.isfile(self.config_path):
                self.load_error = f"Model config not found: {self.config_path}"
                return False

            if self._last_failure_at is not None and self.retry_cooldown_seconds > 0:
                if (time.monotonic() - self._last_failure_at) < self.retry_cooldown_seconds:
                    return False

            t0 = time.perf_counter()
            try:
                with open(self.config_path, "r", encoding="utf-8") as f:
                    cfg = json.load(f)
                raw_id2label = cfg.get("id2label", {})
                parsed_id2label = {int(k): str(v) for k, v in raw_id2label.items()}
                if not parsed_id2label:
                    raise ValueError("Model config id2label mapping is empty.")

                opts = ort.SessionOptions()
                opts.intra_op_num_threads = 2
                opts.inter_op_num_threads = 1
                session = ort.InferenceSession(
                    self.model_path,
                    sess_options=opts,
                    providers=["CPUExecutionProvider"],
                )
                input_name = session.get_inputs()[0].name
                load_ms = round((time.perf_counter() - t0) * 1000.0, 2)

                # Atomic state assignment only after full initialization succeeds
                self._id2label = parsed_id2label
                self._input_name = input_name
                self._session = session
                self.load_time_ms = load_ms
                self.load_error = None
                self._last_failure_at = None
                return True
            except Exception as exc:
                self._session = None
                self._last_failure_at = time.monotonic()
                self.load_error = f"Failed to load ONNX model: {exc}"
                return False

    def predict_top_k(
        self,
        image_bytes: bytes,
        k: int = 3,
        content_type: Optional[str] = None,
        validated_image: Optional[Image.Image] = None,
    ) -> List[Dict[str, Any]]:
        """Run CPU inference on image bytes (or a pre-validated RGB Image) and return top-k predictions."""
        if not self.ensure_loaded() or self._session is None or self._input_name is None:
            raise RuntimeError(self.load_error or "Food vision model is unavailable.")

        tensor = (
            preprocess_pil_image(validated_image)
            if validated_image is not None
            else preprocess_image(image_bytes, content_type=content_type)
        )
        outputs = self._session.run(None, {self._input_name: tensor})
        logits = np.asarray(outputs[0][0], dtype=np.float32)
        probs = _softmax(logits)

        k_clamped = max(1, min(k, len(probs)))
        top_indices = np.argsort(probs)[::-1][:k_clamped]

        results: List[Dict[str, Any]] = []
        for idx in top_indices:
            label = self._id2label.get(int(idx), f"class_{int(idx)}")
            conf = round(float(probs[int(idx)]), 4)
            results.append({
                "label": label,
                "display_label": label.replace("_", " ").title(),
                "confidence": conf,
                "confidence_level": classify_confidence(conf),
            })
        return results
