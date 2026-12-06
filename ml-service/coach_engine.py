"""
Local CPU-only AI Fitness Coach enrichment engine.

Generates structured, non-medical coaching insights and recommendations
from anonymized numeric and categorical fitness metrics.
"""

from typing import List, Optional
from pydantic import BaseModel, ConfigDict, Field, field_validator


COACH_MODEL_NAME = "flexfit-local-coach-cpu-v1"
COACH_DISCLAIMER = (
    "General fitness and wellness guidance only, not medical advice or diagnosis. "
    "Stop any exercise that causes discomfort and consult a qualified professional for health concerns."
)

LOWER_BODY_KEYWORDS = ("knee", "ankle", "hip", "leg", "foot", "calf", "hamstring", "quad")
BACK_KEYWORDS = ("back", "spine", "lumbar", "neck")
UPPER_BODY_KEYWORDS = ("shoulder", "wrist", "elbow", "arm", "hand", "rotator")


class CoachInsightsRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    fitness_goal: Optional[str] = Field(default="general_fitness", max_length=50)
    experience_level: Optional[str] = Field(default="beginner", max_length=30)
    workout_location: Optional[str] = Field(default="home", max_length=30)
    diet_preference: Optional[str] = Field(default="none", max_length=30)
    age_bracket: Optional[str] = Field(default=None, max_length=20)

    workouts_completed_7d: int = Field(..., ge=0, le=50)
    active_workout_minutes_7d: int = Field(..., ge=0, le=3000)
    calories_burned_7d: int = Field(..., ge=0, le=50000)
    consecutive_active_days: int = Field(..., ge=0, le=365)
    days_with_nutrition_logs_7d: int = Field(..., ge=0, le=7)

    average_daily_calories: Optional[int] = Field(default=None, ge=0, le=12000)
    target_calories: Optional[int] = Field(default=None, ge=800, le=8000)
    average_daily_protein_g: Optional[float] = Field(default=None, ge=0.0, le=500.0)
    target_protein_g: Optional[float] = Field(default=None, ge=0.0, le=400.0)

    core_tasks_completed_7d: int = Field(default=0, ge=0, le=100)
    preferred_workout_duration_min: Optional[int] = Field(default=30, ge=5, le=240)
    limitations: List[str] = Field(default_factory=list, max_length=10)

    @field_validator("limitations")
    @classmethod
    def validate_limitations(cls, values: List[str]) -> List[str]:
        cleaned: List[str] = []
        for item in values:
            text = (item or "").strip()
            if not text:
                raise ValueError("Limitation entries must not be blank.")
            if len(text) > 60:
                raise ValueError("Each limitation entry must be at most 60 characters.")
            cleaned.append(text)
        return cleaned


class CoachInsightItem(BaseModel):
    category: str
    title: str
    detail: str
    priority: str


class CoachRecommendationItem(BaseModel):
    category: str
    title: str
    explanation: str
    priority: str


class CoachInsightsResponse(BaseModel):
    success: bool = True
    insights: List[CoachInsightItem]
    recommendations: List[CoachRecommendationItem]
    model_name: str = COACH_MODEL_NAME
    disclaimer: str = COACH_DISCLAIMER


def _norm(value: Optional[str], default: str = "") -> str:
    return (value or default).strip().lower()


def _has_keyword(limitations: List[str], keywords: tuple[str, ...]) -> bool:
    joined = " ".join(limitations).lower()
    return any(kw in joined for kw in keywords)


def generate_coach_insights(req: CoachInsightsRequest) -> CoachInsightsResponse:
    insights: List[CoachInsightItem] = []
    recommendations: List[CoachRecommendationItem] = []

    goal = _norm(req.fitness_goal, "general fitness")
    level = _norm(req.experience_level, "beginner")
    diet = _norm(req.diet_preference, "none")
    duration = req.preferred_workout_duration_min or 30

    # 1. Workout consistency
    if req.workouts_completed_7d >= 4:
        insights.append(CoachInsightItem(
            category="consistency",
            title="Strong weekly training rhythm",
            detail=(
                f"You completed {req.workouts_completed_7d} workouts totaling "
                f"{req.active_workout_minutes_7d} active minutes in the last 7 days."
            ),
            priority="low",
        ))
        recommendations.append(CoachRecommendationItem(
            category="workout",
            title="Maintain steady progression",
            explanation=(
                f"With {req.workouts_completed_7d} sessions logged this week at a {level} level, "
                f"keep your {duration}-minute cadence consistent while alternating muscle groups."
            ),
            priority="medium",
        ))
    elif req.workouts_completed_7d >= 1:
        insights.append(CoachInsightItem(
            category="consistency",
            title="Building workout momentum",
            detail=(
                f"You logged {req.workouts_completed_7d} workout(s) and "
                f"{req.core_tasks_completed_7d} core task(s) over the last 7 days."
            ),
            priority="medium",
        ))
        recommendations.append(CoachRecommendationItem(
            category="workout",
            title=f"Schedule one additional {duration}-minute session",
            explanation=(
                f"Adding one extra structured {duration}-minute workout this week supports your "
                f"{goal.replace('_', ' ')} goal without overreaching."
            ),
            priority="medium",
        ))
    else:
        insights.append(CoachInsightItem(
            category="consistency",
            title="Fresh weekly slate",
            detail="No workouts have been logged in the past 7 days yet.",
            priority="high",
        ))
        recommendations.append(CoachRecommendationItem(
            category="workout",
            title="Start with a 15-minute low-friction session",
            explanation=(
                "A short, manageable session today builds momentum and helps establish a "
                "sustainable weekly routine."
            ),
            priority="high",
        ))

    # 2. Recovery
    if req.consecutive_active_days >= 4 or req.active_workout_minutes_7d >= 240:
        insights.append(CoachInsightItem(
            category="recovery",
            title="Elevated weekly training load",
            detail=(
                f"You have {req.consecutive_active_days} consecutive active day(s) and "
                f"{req.active_workout_minutes_7d} active minutes this week."
            ),
            priority="high",
        ))
        recommendations.append(CoachRecommendationItem(
            category="recovery",
            title="Prioritize an active recovery or mobility day",
            explanation=(
                "Back-to-back training days increase cumulative fatigue. A 10-15 minute "
                "gentle mobility session and 7-8 hours of sleep support recovery."
            ),
            priority="high",
        ))
    elif req.consecutive_active_days >= 2:
        insights.append(CoachInsightItem(
            category="recovery",
            title="Moderate consecutive training load",
            detail=f"You are on a {req.consecutive_active_days}-day active streak.",
            priority="medium",
        ))
        recommendations.append(CoachRecommendationItem(
            category="recovery",
            title="Include a 5-10 minute cool-down stretch",
            explanation=(
                "Light stretching and steady hydration after consecutive sessions help "
                "maintain mobility for your next workout."
            ),
            priority="medium",
        ))
    else:
        insights.append(CoachInsightItem(
            category="recovery",
            title="Balanced recovery window",
            detail="Current consecutive-day fatigue appears low to moderate.",
            priority="low",
        ))

    # 3. Nutrition
    if req.days_with_nutrition_logs_7d == 0 or req.average_daily_calories is None:
        insights.append(CoachInsightItem(
            category="nutrition",
            title="Nutrition history pending",
            detail="No recent meal logs are available to evaluate calorie and protein trends.",
            priority="medium",
        ))
        recommendations.append(CoachRecommendationItem(
            category="nutrition",
            title="Log meals for 3+ days",
            explanation=(
                "Logging regular meals helps compare your daily intake against your "
                "calorie and protein targets."
            ),
            priority="medium",
        ))
    else:
        if req.target_calories is not None:
            diff = req.average_daily_calories - req.target_calories
            if abs(diff) <= 180:
                insights.append(CoachInsightItem(
                    category="nutrition",
                    title="Calorie intake aligned with target",
                    detail=(
                        f"7-day average ({req.average_daily_calories} kcal/day) is close to your "
                        f"{req.target_calories} kcal target."
                    ),
                    priority="low",
                ))
            elif diff < -180:
                insights.append(CoachInsightItem(
                    category="nutrition",
                    title="Calorie intake below target",
                    detail=(
                        f"7-day average ({req.average_daily_calories} kcal/day) is {abs(diff)} kcal "
                        f"below your {req.target_calories} kcal target."
                    ),
                    priority="medium",
                ))
                recommendations.append(CoachRecommendationItem(
                    category="nutrition",
                    title="Add a balanced nutrient-dense snack",
                    explanation=(
                        "Closing a large calorie gap with whole foods helps sustain training "
                        "energy and recovery."
                    ),
                    priority="medium",
                ))
            else:
                insights.append(CoachInsightItem(
                    category="nutrition",
                    title="Calorie intake above target",
                    detail=(
                        f"7-day average ({req.average_daily_calories} kcal/day) is {diff} kcal "
                        f"above your {req.target_calories} kcal target."
                    ),
                    priority="medium",
                ))
                recommendations.append(CoachRecommendationItem(
                    category="nutrition",
                    title="Emphasize high-fiber, high-protein portions",
                    explanation=(
                        "Prioritizing lean protein and vegetables increases satiety while "
                        "supporting your calorie target."
                    ),
                    priority="medium",
                ))

        if (
            req.average_daily_protein_g is not None
            and req.target_protein_g is not None
            and req.target_protein_g > 0
        ):
            ratio = req.average_daily_protein_g / req.target_protein_g
            if ratio < 0.85:
                protein_hint = (
                    "dal, paneer, curd, soy, or legumes"
                    if "veg" in diet
                    else "eggs, lean poultry, fish, dal, paneer, or Greek yogurt"
                )
                recommendations.append(CoachRecommendationItem(
                    category="nutrition",
                    title="Boost daily protein intake",
                    explanation=(
                        f"Your 7-day average ({req.average_daily_protein_g:.1f}g/day) is below your "
                        f"{req.target_protein_g:.0f}g target; consider adding {protein_hint}."
                    ),
                    priority="high",
                ))

    # 4. Activity & limitations
    if req.limitations:
        limitation_summary = ", ".join(req.limitations)
        insights.append(CoachInsightItem(
            category="activity",
            title="Exercise limitations factored in",
            detail=f"Recommendations account for recorded limitation(s): {limitation_summary}.",
            priority="high",
        ))
        if _has_keyword(req.limitations, LOWER_BODY_KEYWORDS):
            recommendations.append(CoachRecommendationItem(
                category="activity",
                title="Favor low-impact and upper-body movements",
                explanation=(
                    "Because lower-body limitations were noted, prioritize upper-body, core, "
                    "or gentle seated mobility work and avoid high-impact jumping."
                ),
                priority="high",
            ))
        elif _has_keyword(req.limitations, BACK_KEYWORDS):
            recommendations.append(CoachRecommendationItem(
                category="activity",
                title="Prioritize neutral-spine, controlled core work",
                explanation=(
                    "Because back or spine limitations were noted, use controlled ranges of "
                    "motion and avoid heavy axial loading or jerky twisting."
                ),
                priority="high",
            ))
        elif _has_keyword(req.limitations, UPPER_BODY_KEYWORDS):
            recommendations.append(CoachRecommendationItem(
                category="activity",
                title="Focus on lower-body and low-strain mobility",
                explanation=(
                    "Because upper-body limitations were noted, emphasize lower-body "
                    "conditioning and gentle range-of-motion drills."
                ),
                priority="high",
            ))
        else:
            recommendations.append(CoachRecommendationItem(
                category="activity",
                title="Use controlled, pain-free ranges of motion",
                explanation=(
                    "Modify intensity around your recorded limitations and stop any movement "
                    "that causes discomfort."
                ),
                priority="high",
            ))
    else:
        activity_status = (
            "Meets or exceeds 150 active minutes this week."
            if req.active_workout_minutes_7d >= 150
            else f"{max(0, 150 - req.active_workout_minutes_7d)} active minutes away from a 150-minute weekly movement benchmark."
        )
        insights.append(CoachInsightItem(
            category="activity",
            title="Weekly active movement summary",
            detail=activity_status,
            priority="low" if req.active_workout_minutes_7d >= 150 else "medium",
        ))

    return CoachInsightsResponse(
        success=True,
        insights=insights,
        recommendations=recommendations,
        model_name=COACH_MODEL_NAME,
        disclaimer=COACH_DISCLAIMER,
    )
