"""
FlexFit Machine Learning Service (FastAPI)
Phase 1: Foundation & Health Diagnostic Service
"""

import logging
import os
import sys
import time
import platform
from contextlib import asynccontextmanager
from datetime import datetime, timezone
import anyio
from fastapi import FastAPI, File, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool
from typing import Dict, Any, Optional

from nutrition_catalog import FoodNutritionCatalog
from food_vision import (
    FoodVisionClassifier,
    ImageValidationError,
    MAX_UPLOAD_BYTES,
    MODEL_DISPLAY_NAME,
    validate_image_bytes,
)
from coach_engine import (
    COACH_MODEL_NAME,
    CoachInsightsRequest,
    CoachInsightsResponse,
    generate_coach_insights,
)

logger = logging.getLogger("flexfit.ml")

food_catalog = FoodNutritionCatalog()
food_vision = FoodVisionClassifier()


@asynccontextmanager
async def lifespan(fastapi_app: FastAPI):
    """Manage FastAPI startup and graceful ONNX session cleanup on shutdown."""
    try:
        yield
    finally:
        food_vision.close()


app = FastAPI(
    title="FlexFit Machine Learning Service",
    description="Python microservice providing ML workout recommendations, predictive health analytics, and AI assistance.",
    version="1.0.0-SNAPSHOT",
    lifespan=lifespan,
)

# Bound concurrent CPU-bound ONNX predictions to avoid thread/memory exhaustion on CPU-only hosts
MAX_CONCURRENT_INFERENCES = max(1, int(os.getenv("ML_MAX_CONCURRENT_INFERENCES", "2")))
_inference_limiter = anyio.CapacityLimiter(MAX_CONCURRENT_INFERENCES)

# Configure CORS origins via environment variable (no wildcard with credentials)
_raw_origins = os.getenv("ML_CORS_ALLOWED_ORIGINS", "http://localhost:8080,http://127.0.0.1:8080")
ALLOWED_ORIGINS = [
    origin.strip()
    for origin in _raw_origins.split(",")
    if origin.strip() and origin.strip() != "*"
]

app.add_middleware(
    CORSMiddleware,
    allow_origins=ALLOWED_ORIGINS,
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Authorization", "Content-Type"],
)


class HealthResponse(BaseModel):
    status: str
    service: str
    version: str
    timestamp: str
    model_status: str
    system_info: Dict[str, Any]


@app.get("/health", response_model=HealthResponse)
def get_health():
    """
    Health check endpoint reporting ML microservice operational status.
    """
    vision_health = food_vision.get_health_status()
    return HealthResponse(
        status="UP",
        service="flexfit-ml-service",
        version="1.0.0-SNAPSHOT",
        timestamp=datetime.now(timezone.utc).isoformat(),
        model_status="PENDING_PHASE_2 (Architecture Ready, No Training in Phase 1)",
        system_info={
            "python_version": sys.version.split()[0],
            "platform": platform.platform(),
            "scikit_learn_ready": True,
            "food_catalog_entries": len(food_catalog),
            **vision_health,
        }
    )


@app.get("/api/v1/models/info")
def get_models_info():
    """
    Returns planned ML model architecture and metadata for subsequent phases.
    """
    return {
        "models": [
            {
                "id": "workout-recommendation-classifier",
                "framework": "scikit-learn",
                "status": "SCHEDULED_PHASE_2",
                "description": "Multi-output classifier for personalized workout routines"
            },
            {
                "id": "calorie-expenditure-regressor",
                "framework": "scikit-learn",
                "status": "SCHEDULED_PHASE_2",
                "description": "Biometric regression model predicting calorie burn"
            },
            {
                "id": "gemini-coach-assistant",
                "framework": "google-genai",
                "status": "SCHEDULED_PHASE_2",
                "description": "Multimodal conversational AI fitness coach"
            },
            {
                "id": "food-vision-classifier",
                "framework": "onnxruntime-cpu",
                "status": "READY_PHASE_2B" if food_vision.model_files_present() else "MODEL_FILE_MISSING",
                "description": "Local INT8 Swin Food-101 ONNX classifier (101 classes, CPU-only)"
            }
        ]
    }


VISION_DISCLAIMER = (
    "Provisional visual recognition estimate only. High confidence does not guarantee "
    "accurate food identification, especially for mixed or regional dishes. "
    "Please review and correct before logging."
)


@app.post("/api/v1/vision/predict-food")
async def predict_food(image: Optional[UploadFile] = File(default=None)):
    """
    Accept a food photograph (JPEG, PNG, WebP up to 5 MB), validate in memory,
    and return top-3 local ONNX Food-101 predictions without storing images.
    """
    if image is None:
        return JSONResponse(
            status_code=400,
            content={
                "success": False,
                "error": "MISSING_IMAGE",
                "message": "No image file provided in 'image' form field.",
            },
        )

    try:
        raw_bytes = await image.read(MAX_UPLOAD_BYTES + 1)
    finally:
        await image.close()

    if len(raw_bytes) > MAX_UPLOAD_BYTES:
        return JSONResponse(
            status_code=413,
            content={
                "success": False,
                "error": "IMAGE_TOO_LARGE",
                "message": f"Image exceeds maximum allowed size of {MAX_UPLOAD_BYTES // (1024 * 1024)} MB.",
            },
        )

    async with _inference_limiter:
        try:
            rgb_image = await run_in_threadpool(validate_image_bytes, raw_bytes, image.content_type)
        except ImageValidationError as exc:
            return JSONResponse(
                status_code=exc.status_code,
                content={
                    "success": False,
                    "error": exc.error_code,
                    "message": str(exc),
                },
            )
        finally:
            del raw_bytes

        try:
            if not await run_in_threadpool(food_vision.ensure_loaded):
                return JSONResponse(
                    status_code=503,
                    content={
                        "success": False,
                        "error": "MODEL_UNAVAILABLE",
                        "message": "Food vision model is currently unavailable.",
                    },
                )

            t0 = time.perf_counter()
            try:
                predictions = await run_in_threadpool(
                    food_vision.predict_top_k,
                    b"",
                    3,
                    image.content_type,
                    validated_image=rgb_image,
                )
            except ImageValidationError as exc:
                return JSONResponse(
                    status_code=exc.status_code,
                    content={"success": False, "error": exc.error_code, "message": str(exc)},
                )
            except Exception:
                logger.exception("Food recognition inference failed")
                return JSONResponse(
                    status_code=500,
                    content={
                        "success": False,
                        "error": "INFERENCE_FAILED",
                        "message": "Food recognition inference failed due to an internal error.",
                    },
                )

            inference_time_ms = round((time.perf_counter() - t0) * 1000.0, 2)
        finally:
            await run_in_threadpool(rgb_image.close)
    return {
        "success": True,
        "predictions": predictions[:3],
        "model_name": MODEL_DISPLAY_NAME,
        "inference_time_ms": inference_time_ms,
        "disclaimer": VISION_DISCLAIMER,
    }


@app.post("/api/v1/coach/insights", response_model=CoachInsightsResponse)
def get_coach_insights(request: CoachInsightsRequest):
    """
    Generate anonymized, CPU-only fitness coaching insights and recommendations.
    Read-only endpoint: accepts only numeric/categorical metrics, no PII.
    """
    return generate_coach_insights(request)


def is_reload_enabled() -> bool:
    """Return True only when ML_RELOAD is explicitly enabled for local development."""
    return os.getenv("ML_RELOAD", "false").strip().lower() in {"1", "true", "yes", "on"}


if __name__ == "__main__":
    import uvicorn
    uvicorn.run("app:app", host="0.0.0.0", port=8000, reload=is_reload_enabled())
