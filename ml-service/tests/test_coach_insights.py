"""
Unit & API tests for FastAPI AI Fitness Coach endpoint (POST /api/v1/coach/insights).
"""

import os
import socket
import sys
import pytest
from pydantic import ValidationError

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

import app as ml_app
from coach_engine import (
    COACH_MODEL_NAME,
    CoachInsightsRequest,
    generate_coach_insights,
)


def _valid_payload(**overrides):
    base = {
        "fitness_goal": "weight_loss",
        "experience_level": "beginner",
        "workout_location": "home",
        "diet_preference": "vegetarian",
        "age_bracket": "18-29",
        "workouts_completed_7d": 3,
        "active_workout_minutes_7d": 110,
        "calories_burned_7d": 650,
        "consecutive_active_days": 2,
        "days_with_nutrition_logs_7d": 4,
        "average_daily_calories": 1850,
        "target_calories": 1900,
        "average_daily_protein_g": 62.0,
        "target_protein_g": 90.0,
        "core_tasks_completed_7d": 6,
        "preferred_workout_duration_min": 30,
        "limitations": [],
    }
    base.update(overrides)
    return base


def test_coach_insights_route_registered():
    routes = [r for r in ml_app.app.routes if getattr(r, "path", None) == "/api/v1/coach/insights"]
    assert len(routes) == 1
    assert "POST" in getattr(routes[0], "methods", set())


def test_valid_coach_request():
    req = CoachInsightsRequest(**_valid_payload())
    resp = ml_app.get_coach_insights(req)

    assert resp.success is True
    assert resp.model_name == COACH_MODEL_NAME
    assert "not medical advice" in resp.disclaimer.lower()

    categories = {item.category for item in resp.insights}
    assert {"consistency", "recovery", "nutrition", "activity"}.issubset(categories)
    assert len(resp.recommendations) >= 2
    for rec in resp.recommendations:
        assert rec.title
        assert rec.explanation
        assert rec.priority in {"high", "medium", "low"}


def test_rejects_pii_or_unknown_fields():
    payload = _valid_payload(username="alice", email="alice@example.com")
    with pytest.raises(ValidationError):
        CoachInsightsRequest(**payload)


def test_missing_required_fields():
    payload = _valid_payload()
    del payload["workouts_completed_7d"]
    with pytest.raises(ValidationError):
        CoachInsightsRequest(**payload)

    payload2 = _valid_payload()
    del payload2["consecutive_active_days"]
    with pytest.raises(ValidationError):
        CoachInsightsRequest(**payload2)


@pytest.mark.parametrize(
    "field,bad_value",
    [
        ("workouts_completed_7d", -1),
        ("workouts_completed_7d", 99),
        ("active_workout_minutes_7d", -5),
        ("days_with_nutrition_logs_7d", 8),
        ("average_daily_calories", 25000),
        ("target_calories", 200),
        ("average_daily_protein_g", -2.0),
        ("limitations", ["   "]),
        ("limitations", ["x" * 61]),
    ],
)
def test_extreme_or_invalid_metric_values(field, bad_value):
    payload = _valid_payload(**{field: bad_value})
    with pytest.raises(ValidationError):
        CoachInsightsRequest(**payload)


def test_recovery_recommendations_for_high_streak_and_minutes():
    req = CoachInsightsRequest(
        **_valid_payload(consecutive_active_days=5, active_workout_minutes_7d=280)
    )
    resp = generate_coach_insights(req)

    recovery_insights = [i for i in resp.insights if i.category == "recovery"]
    recovery_recs = [r for r in resp.recommendations if r.category == "recovery"]

    assert recovery_insights and recovery_insights[0].priority == "high"
    assert recovery_recs and recovery_recs[0].priority == "high"
    assert "recovery" in recovery_recs[0].title.lower() or "mobility" in recovery_recs[0].title.lower()


def test_injury_and_limitation_handling_without_medical_diagnosis():
    knee_req = CoachInsightsRequest(**_valid_payload(limitations=["mild knee discomfort"]))
    knee_resp = generate_coach_insights(knee_req)

    activity_insights = [i for i in knee_resp.insights if i.category == "activity"]
    activity_recs = [r for r in knee_resp.recommendations if r.category == "activity"]
    assert activity_insights
    assert "knee" in activity_insights[0].detail.lower()
    assert activity_recs
    assert "upper-body" in activity_recs[0].explanation.lower() or "low-impact" in activity_recs[0].title.lower()

    back_req = CoachInsightsRequest(**_valid_payload(limitations=["lower back stiffness"]))
    back_resp = generate_coach_insights(back_req)
    back_recs = [r for r in back_resp.recommendations if r.category == "activity"]
    assert back_recs and "neutral-spine" in back_recs[0].title.lower()


def test_no_external_network_dependency(monkeypatch):
    def fail_network(*args, **kwargs):
        raise AssertionError("External network access is forbidden in local coach engine")

    monkeypatch.setattr(socket, "create_connection", fail_network)
    req = CoachInsightsRequest(**_valid_payload(workouts_completed_7d=0, days_with_nutrition_logs_7d=0))
    resp = ml_app.get_coach_insights(req)
    assert resp.success is True
