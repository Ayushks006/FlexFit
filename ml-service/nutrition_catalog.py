"""
Local, offline-ready food nutrition catalog for FlexFit ML Service.
Supports alias searching and proportional serving-size scaling.
"""

import json
import os
from dataclasses import dataclass
from typing import Dict, List, Optional, Any


DEFAULT_CATALOG_PATH = os.path.join(
    os.path.dirname(os.path.abspath(__file__)),
    "data",
    "food_nutrition_catalog.json",
)


@dataclass(frozen=True)
class FoodEntry:
    id: str
    display_name: str
    aliases: List[str]
    category: str
    serving_description: str
    serving_weight_g: float
    calories_per_100g: float
    protein_per_100g: float
    carbs_per_100g: float
    fats_per_100g: float
    data_source: str
    is_estimated: bool


class FoodNutritionCatalog:
    """Loads local JSON nutrition data and provides search and scaling."""

    def __init__(self, catalog_path: str = DEFAULT_CATALOG_PATH):
        if not os.path.isfile(catalog_path):
            raise FileNotFoundError(f"Nutrition catalog not found: {catalog_path}")

        with open(catalog_path, "r", encoding="utf-8") as f:
            raw = json.load(f)

        self.version: str = raw.get("catalog_version", "1.0.0")
        self.entries: List[FoodEntry] = []
        self._by_id: Dict[str, FoodEntry] = {}

        for item in raw.get("foods", []):
            entry = FoodEntry(
                id=str(item["id"]),
                display_name=str(item["display_name"]),
                aliases=[str(a).lower() for a in item.get("aliases", [])],
                category=str(item.get("category", "General")),
                serving_description=str(item.get("serving_description", "1 serving")),
                serving_weight_g=float(item["serving_weight_g"]),
                calories_per_100g=float(item["calories_per_100g"]),
                protein_per_100g=float(item["protein_per_100g"]),
                carbs_per_100g=float(item["carbs_per_100g"]),
                fats_per_100g=float(item["fats_per_100g"]),
                data_source=str(item.get("data_source", "Unknown")),
                is_estimated=bool(item.get("is_estimated", True)),
            )
            self.entries.append(entry)
            self._by_id[entry.id] = entry

    def __len__(self) -> int:
        return len(self.entries)

    def get_by_id(self, food_id: str) -> Optional[FoodEntry]:
        if not food_id or not isinstance(food_id, str):
            return None
        return self._by_id.get(food_id.strip().lower())

    def search(self, query: str, limit: int = 10) -> List[FoodEntry]:
        """Search foods by display name, alias, ID, or category."""
        if not query or not isinstance(query, str):
            return []
        norm = query.strip().lower().replace("_", " ")
        if not norm:
            return []

        scored = []
        for entry in self.entries:
            name_lower = entry.display_name.lower()
            id_norm = entry.id.replace("_", " ")
            score = 0

            if norm == name_lower or norm == id_norm or norm in entry.aliases:
                score = 100
            elif any(a.startswith(norm) for a in entry.aliases) or name_lower.startswith(norm):
                score = 80
            elif norm in name_lower or any(norm in a for a in entry.aliases):
                score = 60
            elif norm in entry.category.lower():
                score = 30
            else:
                tokens = [t for t in norm.split() if len(t) >= 2]
                if tokens and any(t in name_lower or any(t in a for a in entry.aliases) for t in tokens):
                    score = 20

            if score > 0:
                scored.append((score, entry))

        scored.sort(key=lambda pair: (-pair[0], pair[1].display_name))
        return [pair[1] for pair in scored[: max(1, limit)]]

    def calculate_nutrition(
        self,
        food_id: str,
        serving_grams: Optional[float] = None,
        servings: float = 1.0,
    ) -> Dict[str, Any]:
        """Compute proportional calories and macronutrients for a food item."""
        entry = self.get_by_id(food_id)
        if entry is None:
            raise ValueError(f"Unknown food_id: {food_id}")

        if serving_grams is not None:
            if serving_grams <= 0:
                raise ValueError("serving_grams must be positive")
            grams = float(serving_grams)
        else:
            if servings <= 0:
                raise ValueError("servings must be positive")
            grams = entry.serving_weight_g * float(servings)

        factor = grams / 100.0
        return {
            "food_id": entry.id,
            "display_name": entry.display_name,
            "category": entry.category,
            "serving_description": entry.serving_description,
            "serving_weight_g": round(grams, 1),
            "calories": round(entry.calories_per_100g * factor),
            "protein_g": round(entry.protein_per_100g * factor, 1),
            "carbs_g": round(entry.carbs_per_100g * factor, 1),
            "fats_g": round(entry.fats_per_100g * factor, 1),
            "data_source": entry.data_source,
            "is_estimated": entry.is_estimated,
        }
