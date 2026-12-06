"""
Unit & Integration Tests for FlexFit ML Service
"""

import os
import sys
import anyio
import httpx
import pytest

# Ensure ml-service root is in sys.path
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import app


class AsgiTestClient:
    """
    In-process ASGI test client backed by httpx.AsyncClient + ASGITransport.
    Exercises full FastAPI routing, CORSMiddleware, multipart parsing, and 422 validation
    without opening Windows TCP loopback sockets.
    """
    def __init__(self, fastapi_app):
        self.app = fastapi_app

    def request(self, method: str, path: str, **kwargs) -> httpx.Response:
        async def _send():
            transport = httpx.ASGITransport(app=self.app)
            async with httpx.AsyncClient(transport=transport, base_url="http://test") as ac:
                return await ac.request(method, path, **kwargs)

        return anyio.run(_send, backend="asyncio")

    def get(self, path: str, **kwargs) -> httpx.Response:
        return self.request("GET", path, **kwargs)

    def post(self, path: str, **kwargs) -> httpx.Response:
        return self.request("POST", path, **kwargs)

    def options(self, path: str, **kwargs) -> httpx.Response:
        return self.request("OPTIONS", path, **kwargs)


client = AsgiTestClient(app)


def test_health_endpoint():
    """Verify /health returns HTTP 200, status UP, and system info."""
    response = client.get("/health")
    assert response.status_code == 200

    data = response.json()
    assert data["status"] == "UP"
    assert data["service"] == "flexfit-ml-service"
    assert "PENDING_PHASE_2" in data["model_status"]
    assert "python_version" in data["system_info"]


def test_models_info_endpoint():
    """Verify /api/v1/models/info returns planned model metadata."""
    response = client.get("/api/v1/models/info")
    assert response.status_code == 200

    data = response.json()
    assert "models" in data
    assert len(data["models"]) >= 3
    model_ids = [m["id"] for m in data["models"]]
    assert "workout-recommendation-classifier" in model_ids
    assert "gemini-coach-assistant" in model_ids
    assert "food-vision-classifier" in model_ids


# ==================== PHASE 2A: NUTRITION CATALOG TESTS ====================

def test_food_catalog_loading_and_indian_coverage():
    """Verify local catalog loads all prioritized Indian foods with provenance."""
    from nutrition_catalog import FoodNutritionCatalog

    catalog = FoodNutritionCatalog()
    assert len(catalog) >= 26

    required_ids = [
        "roti_chapati", "plain_rice", "dal_tadka", "idli", "masala_dosa",
        "poha", "upma", "khichdi", "paneer_bhurji", "palak_paneer",
        "chole", "rajma", "chicken_curry", "grilled_chicken", "boiled_eggs",
        "omelette", "curd", "milk", "oats", "banana", "apple",
    ]
    for fid in required_ids:
        entry = catalog.get_by_id(fid)
        assert entry is not None, f"Missing required food: {fid}"
        assert entry.data_source
        assert entry.serving_weight_g > 0


def test_food_alias_searching():
    """Verify alias searches resolve Indian and global household names."""
    from nutrition_catalog import FoodNutritionCatalog

    catalog = FoodNutritionCatalog()
    for alias in ["chapati", "roti", "phulka"]:
        matches = catalog.search(alias)
        assert matches and matches[0].id == "roti_chapati"

    assert catalog.search("dahi")[0].id == "curd"
    assert catalog.search("chawal")[0].id == "plain_rice"
    assert catalog.search("anda")[0].id == "boiled_eggs"
    assert catalog.search("kela")[0].id == "banana"
    assert catalog.search("seb")[0].id == "apple"


def test_nutrition_calculations_and_serving_scaling():
    """Verify proportional calorie and macro scaling by servings and custom grams."""
    from nutrition_catalog import FoodNutritionCatalog

    catalog = FoodNutritionCatalog()
    one_roti = catalog.calculate_nutrition("roti_chapati", servings=1.0)
    two_rotis = catalog.calculate_nutrition("roti_chapati", servings=2.0)
    custom_70g = catalog.calculate_nutrition("roti_chapati", serving_grams=70.0)

    assert one_roti["serving_weight_g"] == 35.0
    assert two_rotis["serving_weight_g"] == 70.0
    assert two_rotis["calories"] == custom_70g["calories"]
    assert two_rotis["protein_g"] == pytest.approx(one_roti["protein_g"] * 2, abs=0.2)
    assert one_roti["is_estimated"] is True


def test_invalid_food_queries():
    """Verify empty, unknown, and invalid-quantity queries are handled safely."""
    from nutrition_catalog import FoodNutritionCatalog

    catalog = FoodNutritionCatalog()
    assert catalog.search("") == []
    assert catalog.search("   ") == []
    assert catalog.search("nonexistent_dish_xyz_123") == []
    assert catalog.get_by_id("unknown_id") is None

    with pytest.raises(ValueError):
        catalog.calculate_nutrition("unknown_id")
    with pytest.raises(ValueError):
        catalog.calculate_nutrition("apple", servings=0)
    with pytest.raises(ValueError):
        catalog.calculate_nutrition("apple", serving_grams=-10)


# ==================== PHASE 2A: FOOD VISION MODEL TESTS ====================

def test_image_preprocessing_valid_and_invalid():
    """Verify Pillow preprocessing outputs (1, 3, 224, 224) float32 and rejects bad bytes."""
    import io
    import numpy as np
    from PIL import Image
    from food_vision import preprocess_image

    buf = io.BytesIO()
    Image.new("RGB", (320, 240), color=(200, 120, 60)).save(buf, format="JPEG")
    tensor = preprocess_image(buf.getvalue())

    assert tensor.shape == (1, 3, 224, 224)
    assert tensor.dtype == np.float32

    with pytest.raises(ValueError):
        preprocess_image(b"")
    with pytest.raises(ValueError):
        preprocess_image(b"not-an-image-payload")


def test_missing_and_corrupted_model_handling(tmp_path):
    """Verify missing or corrupted ONNX files fail gracefully without crashing."""
    from food_vision import FoodVisionClassifier

    missing = FoodVisionClassifier(model_dir=str(tmp_path / "missing"))
    assert missing.model_files_present() is False
    assert missing.ensure_loaded() is False
    assert missing.load_error is not None
    with pytest.raises(RuntimeError):
        missing.predict_top_k(b"123")

    bad_dir = tmp_path / "corrupt"
    bad_dir.mkdir()
    (bad_dir / "config.json").write_text('{"id2label": {"0": "apple_pie"}}', encoding="utf-8")
    (bad_dir / "model_int8.onnx").write_bytes(b"corrupted-onnx-bytes")

    corrupt = FoodVisionClassifier(model_dir=str(bad_dir))
    assert corrupt.model_files_present() is True
    assert corrupt.ensure_loaded() is False
    assert "Failed to load ONNX model" in (corrupt.load_error or "")


def test_top3_prediction_structure():
    """Verify CPU ONNX inference returns top-3 predictions with valid confidence scores."""
    import io
    from PIL import Image
    from food_vision import FoodVisionClassifier

    classifier = FoodVisionClassifier()
    if not classifier.model_files_present():
        pytest.skip("ONNX model file not downloaded")

    buf = io.BytesIO()
    Image.new("RGB", (256, 256), color=(210, 140, 70)).save(buf, format="JPEG")
    preds = classifier.predict_top_k(buf.getvalue(), k=3)

    assert len(preds) == 3
    for p in preds:
        assert "label" in p and isinstance(p["label"], str)
        assert "display_label" in p and isinstance(p["display_label"], str)
        assert 0.0 <= p["confidence"] <= 1.0
    assert preds[0]["confidence"] >= preds[1]["confidence"] >= preds[2]["confidence"]


# ==================== PHASE 2B: /api/v1/vision/predict-food TESTS ====================

def _make_upload_file(content: bytes, filename: str, content_type: str):
    import io
    from fastapi import UploadFile
    from starlette.datastructures import Headers

    return UploadFile(
        file=io.BytesIO(content),
        filename=filename,
        headers=Headers({"content-type": content_type}),
    )


def _encode_test_image(fmt: str, size=(256, 256)) -> bytes:
    import io
    from PIL import Image

    buf = io.BytesIO()
    Image.new("RGB", size, color=(205, 135, 65)).save(buf, format=fmt)
    return buf.getvalue()


def test_predict_food_route_registered():
    """Verify POST /api/v1/vision/predict-food is registered on FastAPI app."""
    routes = [r for r in app.routes if getattr(r, "path", None) == "/api/v1/vision/predict-food"]
    assert len(routes) == 1
    assert "POST" in getattr(routes[0], "methods", set())


def test_predict_food_valid_jpeg_png_webp_real_cpu():
    """Test valid JPEG, PNG, and WebP uploads through /api/v1/vision/predict-food."""
    import asyncio
    import json
    import app as ml_app

    if not ml_app.food_vision.model_files_present():
        pytest.skip("ONNX model file not downloaded")

    for fmt, ext, mime in [
        ("JPEG", "jpg", "image/jpeg"),
        ("PNG", "png", "image/png"),
        ("WEBP", "webp", "image/webp"),
    ]:
        raw = _encode_test_image(fmt)
        upload = _make_upload_file(raw, f"dish.{ext}", mime)
        resp = asyncio.run(ml_app.predict_food(image=upload))
        body = resp if isinstance(resp, dict) else json.loads(resp.body)

        assert body["success"] is True
        assert len(body["predictions"]) == 3
        assert body["predictions"][0]["confidence"] >= body["predictions"][1]["confidence"] >= body["predictions"][2]["confidence"]
        assert body["predictions"][0]["confidence_level"] in {"High", "Medium", "Low"}
        assert "model_name" in body
        assert body["inference_time_ms"] >= 0
        assert "estimate" in body["disclaimer"].lower()


def test_predict_food_confidence_classification():
    """Verify High (>=0.70), Medium (0.40..0.69), and Low (<0.40) bands."""
    from food_vision import classify_confidence

    assert classify_confidence(0.95) == "High"
    assert classify_confidence(0.70) == "High"
    assert classify_confidence(0.6999) == "Medium"
    assert classify_confidence(0.40) == "Medium"
    assert classify_confidence(0.3999) == "Low"
    assert classify_confidence(0.05) == "Low"


def test_predict_food_missing_and_empty_image():
    """Verify missing image and empty upload return structured 400 errors."""
    import asyncio
    import json
    import app as ml_app

    resp_missing = asyncio.run(ml_app.predict_food(image=None))
    assert resp_missing.status_code == 400
    assert json.loads(resp_missing.body)["error"] == "MISSING_IMAGE"

    resp_empty = asyncio.run(ml_app.predict_food(image=_make_upload_file(b"", "empty.jpg", "image/jpeg")))
    assert resp_empty.status_code == 400
    assert json.loads(resp_empty.body)["error"] == "EMPTY_IMAGE"


def test_predict_food_unsupported_mime_and_magic_bytes():
    """Verify SVG, HTML, executables, and spoofed magic bytes are rejected with 415."""
    import asyncio
    import json
    import app as ml_app

    svg_upload = _make_upload_file(b"<svg xmlns='http://www.w3.org/2000/svg'></svg>", "bad.svg", "image/svg+xml")
    resp_svg = asyncio.run(ml_app.predict_food(image=svg_upload))
    assert resp_svg.status_code == 415
    assert json.loads(resp_svg.body)["error"] == "UNSUPPORTED_MEDIA_TYPE"

    html_upload = _make_upload_file(b"<html>bad</html>", "bad.html", "text/html")
    resp_html = asyncio.run(ml_app.predict_food(image=html_upload))
    assert resp_html.status_code == 415
    assert json.loads(resp_html.body)["error"] == "UNSUPPORTED_MEDIA_TYPE"

    spoofed = _make_upload_file(b"MZ\x90\x00not-a-jpeg", "fake.jpg", "image/jpeg")
    resp_spoof = asyncio.run(ml_app.predict_food(image=spoofed))
    assert resp_spoof.status_code == 415
    assert json.loads(resp_spoof.body)["error"] == "INVALID_MAGIC_BYTES"


def test_predict_food_corrupted_bytes_oversized_and_excessive_dimensions():
    """Verify corrupted JPEG, >5MB payload, and >4096px image dimensions are rejected."""
    import asyncio
    import json
    import app as ml_app
    from food_vision import MAX_UPLOAD_BYTES

    corrupt = _make_upload_file(b"\xff\xd8\xff\xe0corrupted-jpeg-data", "corrupt.jpg", "image/jpeg")
    resp_corrupt = asyncio.run(ml_app.predict_food(image=corrupt))
    assert resp_corrupt.status_code == 400
    assert json.loads(resp_corrupt.body)["error"] == "CORRUPTED_IMAGE"

    oversized = _make_upload_file(b"\xff\xd8\xff" + (b"0" * (MAX_UPLOAD_BYTES + 10)), "huge.jpg", "image/jpeg")
    resp_big = asyncio.run(ml_app.predict_food(image=oversized))
    assert resp_big.status_code == 413
    assert json.loads(resp_big.body)["error"] == "IMAGE_TOO_LARGE"

    huge_dim_png = _encode_test_image("PNG", size=(4500, 4500))
    resp_dim = asyncio.run(ml_app.predict_food(image=_make_upload_file(huge_dim_png, "bomb.png", "image/png")))
    assert resp_dim.status_code == 400
    assert json.loads(resp_dim.body)["error"] == "IMAGE_DIMENSIONS_TOO_LARGE"


def test_predict_food_missing_model_and_inference_failure(monkeypatch):
    """Verify 503 when model is unavailable and 500 when inference raises."""
    import asyncio
    import json
    import app as ml_app

    valid_jpg = _encode_test_image("JPEG")

    monkeypatch.setattr(ml_app.food_vision, "ensure_loaded", lambda: False)
    monkeypatch.setattr(ml_app.food_vision, "load_error", "Model missing in test")
    resp_unavail = asyncio.run(ml_app.predict_food(image=_make_upload_file(valid_jpg, "ok.jpg", "image/jpeg")))
    assert resp_unavail.status_code == 503
    assert json.loads(resp_unavail.body)["error"] == "MODEL_UNAVAILABLE"

    monkeypatch.setattr(ml_app.food_vision, "ensure_loaded", lambda: True)
    def boom(*args, **kwargs):
        raise RuntimeError("Simulated ONNX runtime failure")
    monkeypatch.setattr(ml_app.food_vision, "predict_top_k", boom)
    resp_err = asyncio.run(ml_app.predict_food(image=_make_upload_file(valid_jpg, "ok.jpg", "image/jpeg")))
    assert resp_err.status_code == 500
    assert json.loads(resp_err.body)["error"] == "INFERENCE_FAILED"


# ==================== STEP 7D.3: PERFORMANCE & CONCURRENCY TESTS ====================

def test_concurrent_first_time_model_init_creates_single_session(monkeypatch):
    """Verify concurrent ensure_loaded() calls create exactly one ONNX InferenceSession."""
    import concurrent.futures
    import threading
    import time
    import food_vision as fv

    classifier = fv.FoodVisionClassifier()
    if not classifier.model_files_present():
        pytest.skip("ONNX model file not downloaded")

    init_count = 0
    count_lock = threading.Lock()
    real_session_cls = fv.ort.InferenceSession

    class CountingSession:
        def __init__(self, *args, **kwargs):
            nonlocal init_count
            # Small sleep widens race window if locking were missing
            time.sleep(0.02)
            with count_lock:
                init_count += 1
            self._inner = real_session_cls(*args, **kwargs)

        def get_inputs(self):
            return self._inner.get_inputs()

        def run(self, *args, **kwargs):
            return self._inner.run(*args, **kwargs)

    monkeypatch.setattr(fv.ort, "InferenceSession", CountingSession)

    barrier = threading.Barrier(6)

    def worker():
        barrier.wait()
        return classifier.ensure_loaded()

    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        results = list(pool.map(lambda _: worker(), range(6)))

    assert all(results)
    assert init_count == 1


def test_predict_food_decodes_image_only_once(monkeypatch):
    """Verify /api/v1/vision/predict-food validates/decodes uploaded image bytes only once."""
    import asyncio
    import app as ml_app
    import food_vision as fv

    if not ml_app.food_vision.model_files_present():
        pytest.skip("ONNX model file not downloaded")

    validate_calls = 0
    real_validate = fv.validate_image_bytes

    def counting_validate(image_bytes, content_type=None):
        nonlocal validate_calls
        validate_calls += 1
        return real_validate(image_bytes, content_type=content_type)

    monkeypatch.setattr(ml_app, "validate_image_bytes", counting_validate)
    monkeypatch.setattr(fv, "validate_image_bytes", counting_validate)

    raw = _encode_test_image("JPEG")
    resp = asyncio.run(ml_app.predict_food(image=_make_upload_file(raw, "dish.jpg", "image/jpeg")))
    assert isinstance(resp, dict)
    assert resp["success"] is True
    assert validate_calls == 1


def test_concurrent_predict_food_does_not_block_health(monkeypatch):
    """Verify /health remains responsive on the event loop while predict_food runs in threadpool."""
    import asyncio
    import time
    import app as ml_app

    raw = _encode_test_image("JPEG")
    monkeypatch.setattr(ml_app.food_vision, "ensure_loaded", lambda: True)

    def slow_predict(*args, **kwargs):
        time.sleep(0.15)
        return [
            {"label": "apple_pie", "display_label": "Apple Pie", "confidence": 0.85, "confidence_level": "High"},
            {"label": "cheesecake", "display_label": "Cheesecake", "confidence": 0.10, "confidence_level": "Low"},
            {"label": "donut", "display_label": "Donut", "confidence": 0.05, "confidence_level": "Low"},
        ]

    monkeypatch.setattr(ml_app.food_vision, "predict_top_k", slow_predict)

    async def run_concurrent():
        pred_tasks = [
            asyncio.create_task(ml_app.predict_food(image=_make_upload_file(raw, "dish.jpg", "image/jpeg")))
            for _ in range(3)
        ]
        # Allow prediction tasks to enter threadpool
        await asyncio.sleep(0.01)

        health_times = []
        for _ in range(3):
            t0 = time.perf_counter()
            health_resp = ml_app.get_health()
            health_times.append((time.perf_counter() - t0) * 1000.0)
            assert health_resp.status == "UP"
            await asyncio.sleep(0.01)

        preds = await asyncio.gather(*pred_tasks)
        assert all(p["success"] is True for p in preds)
        assert max(health_times) < 25.0

    asyncio.run(run_concurrent())


def test_ml_reload_env_configuration(monkeypatch):
    """Verify ML_RELOAD defaults to False and only enables reload when explicitly set."""
    import app as ml_app

    monkeypatch.delenv("ML_RELOAD", raising=False)
    assert ml_app.is_reload_enabled() is False

    monkeypatch.setenv("ML_RELOAD", "false")
    assert ml_app.is_reload_enabled() is False

    monkeypatch.setenv("ML_RELOAD", "true")
    assert ml_app.is_reload_enabled() is True

    monkeypatch.setenv("ML_RELOAD", "1")
    assert ml_app.is_reload_enabled() is True


# ==================== STEP 7E.3: ML RELIABILITY TESTS ====================

def test_image_cleanup_and_limiter_bounds_validation(monkeypatch):
    """Verify PIL images are closed after predict_food and validation runs inside _inference_limiter."""
    import asyncio
    import threading
    import time
    import app as ml_app
    import food_vision as fv

    raw = _encode_test_image("JPEG")
    closed_count = 0
    active_validations = 0
    max_active_validations = 0
    lock = threading.Lock()
    real_validate = fv.validate_image_bytes

    def tracking_validate(image_bytes, content_type=None):
        nonlocal active_validations, max_active_validations, closed_count
        with lock:
            active_validations += 1
            max_active_validations = max(max_active_validations, active_validations)
        try:
            time.sleep(0.03)
            img = real_validate(image_bytes, content_type=content_type)
            orig_close = img.close

            def tracked_close():
                nonlocal closed_count
                with lock:
                    closed_count += 1
                orig_close()

            img.close = tracked_close
            return img
        finally:
            with lock:
                active_validations -= 1

    monkeypatch.setattr(ml_app, "validate_image_bytes", tracking_validate)
    monkeypatch.setattr(ml_app.food_vision, "ensure_loaded", lambda: True)
    monkeypatch.setattr(
        ml_app.food_vision,
        "predict_top_k",
        lambda *args, **kwargs: [
            {"label": "apple_pie", "display_label": "Apple Pie", "confidence": 0.9, "confidence_level": "High"}
        ],
    )

    async def run_burst():
        return await asyncio.gather(
            *(ml_app.predict_food(image=_make_upload_file(raw, "dish.jpg", "image/jpeg")) for _ in range(4))
        )

    results = asyncio.run(run_burst())
    assert all(r["success"] is True for r in results)
    assert closed_count == 4
    assert max_active_validations <= ml_app.MAX_CONCURRENT_INFERENCES


def test_atomic_init_cooldown_and_recovery(tmp_path, monkeypatch):
    """Verify atomic state on failed init, retry cooldown, and recovery when valid."""
    import json
    import time
    import food_vision as fv

    model_dir = tmp_path / "model"
    model_dir.mkdir()
    (model_dir / "config.json").write_text(json.dumps({"id2label": {"0": "pizza"}}), encoding="utf-8")
    (model_dir / "model_int8.onnx").write_bytes(b"placeholder")

    classifier = fv.FoodVisionClassifier(model_dir=str(model_dir), retry_cooldown_seconds=0.15)
    attempts = 0
    should_fail = True

    class FakeInput:
        name = "pixel_values"

    class FakeSession:
        def get_inputs(self):
            return [FakeInput()]

    def fake_session_factory(*args, **kwargs):
        nonlocal attempts
        attempts += 1
        if should_fail:
            raise RuntimeError("Simulated corrupt model")
        return FakeSession()

    monkeypatch.setattr(fv.ort, "InferenceSession", fake_session_factory)

    # First attempt fails; _id2label must remain empty (atomic init)
    assert classifier.ensure_loaded() is False
    assert attempts == 1
    assert classifier._id2label == {}

    # Immediate retry hits cooldown (attempts stays 1)
    assert classifier.ensure_loaded() is False
    assert attempts == 1

    # After cooldown expires and model becomes valid, recovery succeeds
    time.sleep(0.18)
    should_fail = False
    assert classifier.ensure_loaded() is True
    assert attempts == 2
    assert classifier._id2label == {0: "pizza"}
    assert classifier.load_error is None


def test_health_readiness_sanitized_errors_and_lifespan_shutdown(monkeypatch):
    """Verify /health readiness fields, sanitized 500/503 messages, and lifespan cleanup."""
    import asyncio
    import json
    import app as ml_app

    health_before = ml_app.get_health()
    assert "food_vision_loaded" in health_before.system_info
    assert "food_vision_status" in health_before.system_info

    raw = _encode_test_image("JPEG")
    monkeypatch.setattr(ml_app.food_vision, "ensure_loaded", lambda: False)
    monkeypatch.setattr(ml_app.food_vision, "load_error", "C:\\secret\\path\\model_int8.onnx missing")
    resp_503 = asyncio.run(ml_app.predict_food(image=_make_upload_file(raw, "ok.jpg", "image/jpeg")))
    assert resp_503.status_code == 503
    body_503 = json.loads(resp_503.body)
    assert "C:\\secret" not in body_503["message"]

    monkeypatch.setattr(ml_app.food_vision, "ensure_loaded", lambda: True)
    monkeypatch.setattr(
        ml_app.food_vision,
        "predict_top_k",
        lambda *args, **kwargs: (_ for _ in ()).throw(RuntimeError("sensitive-internal-detail")),
    )
    resp_500 = asyncio.run(ml_app.predict_food(image=_make_upload_file(raw, "ok.jpg", "image/jpeg")))
    assert resp_500.status_code == 500
    body_500 = json.loads(resp_500.body)
    assert "sensitive-internal-detail" not in body_500["message"]

    # Verify lifespan shutdown closes food_vision
    closed = False
    monkeypatch.setattr(ml_app.food_vision, "close", lambda: nonlocal_close())

    def nonlocal_close():
        nonlocal closed
        closed = True

    async def run_lifespan():
        async with ml_app.lifespan(ml_app.app):
            pass

    anyio.run(run_lifespan, backend="asyncio")
    assert closed is True


def test_asgi_cors_headers_and_422_validation():
    """Verify full ASGI CORSMiddleware headers and 422 RequestValidationError responses."""
    cors_resp = client.options(
        "/health",
        headers={
            "Origin": "http://localhost:8080",
            "Access-Control-Request-Method": "GET",
        },
    )
    assert cors_resp.status_code == 200
    assert cors_resp.headers.get("access-control-allow-origin") == "http://localhost:8080"

    disallowed_cors = client.options(
        "/health",
        headers={
            "Origin": "https://evil.example.com",
            "Access-Control-Request-Method": "GET",
        },
    )
    assert "access-control-allow-origin" not in disallowed_cors.headers

    invalid_coach = client.post("/api/v1/coach/insights", json={"fitness_goal": "weight_loss"})
    assert invalid_coach.status_code == 422
    assert "detail" in invalid_coach.json()


def test_predict_food_via_asgi_multipart():
    """Verify POST /api/v1/vision/predict-food over full ASGI multipart transport."""
    import app as ml_app

    if not ml_app.food_vision.model_files_present():
        pytest.skip("ONNX model file not downloaded")

    raw = _encode_test_image("JPEG")
    resp = client.post(
        "/api/v1/vision/predict-food",
        files={"image": ("dish.jpg", raw, "image/jpeg")},
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["success"] is True
    assert len(body["predictions"]) == 3

    missing_resp = client.post("/api/v1/vision/predict-food")
    assert missing_resp.status_code == 400
    assert missing_resp.json()["error"] == "MISSING_IMAGE"
