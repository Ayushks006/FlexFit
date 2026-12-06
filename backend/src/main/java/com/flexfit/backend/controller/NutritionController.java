package com.flexfit.backend.controller;

import com.flexfit.backend.dto.request.MealCompletionRequest;
import com.flexfit.backend.dto.request.NutritionLogRequest;
import com.flexfit.backend.dto.response.ApiResponse;
import com.flexfit.backend.dto.response.FoodRecommendationDto;
import com.flexfit.backend.dto.response.NutritionLogDto;
import com.flexfit.backend.dto.response.NutritionSummaryDto;
import com.flexfit.backend.dto.response.TaskCompletionResultDto;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.NutritionService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/nutrition")
public class NutritionController {

    private final NutritionService nutritionService;
    private final DailyTaskService dailyTaskService;

    public NutritionController(NutritionService nutritionService, DailyTaskService dailyTaskService) {
        this.nutritionService = nutritionService;
        this.dailyTaskService = dailyTaskService;
    }

    @PostMapping("/complete-recommended")
    public ResponseEntity<ApiResponse<TaskCompletionResultDto>> completeRecommended(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody MealCompletionRequest request) {
        TaskCompletionResultDto result = dailyTaskService.completeRecommendedMeal(
                userDetails.getUsername(), request);
        return ResponseEntity.ok(ApiResponse.success(result.getMessage(), result));
    }

    @GetMapping("/alternatives")
    public ResponseEntity<ApiResponse<List<FoodRecommendationDto>>> getMealAlternatives(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "mealType") String mealType,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        List<FoodRecommendationDto> alternatives = dailyTaskService.getMealAlternatives(
                userDetails.getUsername(), mealType, date);
        return ResponseEntity.ok(ApiResponse.success("Meal alternatives generated", alternatives));
    }

    @PostMapping("/replace-recommended")
    public ResponseEntity<ApiResponse<FoodRecommendationDto>> replaceRecommended(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestBody Map<String, String> body) {
        String mealType = body != null ? body.get("mealType") : null;
        String mealName = body != null ? body.get("mealName") : null;
        String dateRaw = body != null ? body.get("date") : null;
        LocalDate date = (dateRaw != null && !dateRaw.isBlank()) ? LocalDate.parse(dateRaw) : null;

        FoodRecommendationDto replaced = dailyTaskService.replaceRecommendedMeal(
                userDetails.getUsername(), mealType, mealName, date);
        return ResponseEntity.ok(ApiResponse.success("Recommended meal replaced (no extra points awarded)", replaced));
    }

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<NutritionSummaryDto>> getSummary(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        NutritionSummaryDto summary = nutritionService.getDailySummary(userDetails.getUsername(), date);
        return ResponseEntity.ok(ApiResponse.success("Nutrition summary retrieved", summary));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<List<NutritionLogDto>>> getHistory(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        List<NutritionLogDto> history = nutritionService.getNutritionHistory(userDetails.getUsername(), date);
        return ResponseEntity.ok(ApiResponse.success("Nutrition history retrieved", history));
    }

    @GetMapping("/recommendations")
    public ResponseEntity<ApiResponse<List<FoodRecommendationDto>>> getRecommendations(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        List<FoodRecommendationDto> recs = nutritionService.getFoodRecommendations(userDetails.getUsername(), date);
        return ResponseEntity.ok(ApiResponse.success("Food recommendations generated", recs));
    }

    @PostMapping("/logs")
    public ResponseEntity<ApiResponse<NutritionLogDto>> logMeal(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody NutritionLogRequest request) {
        NutritionLogDto created = nutritionService.logMeal(userDetails.getUsername(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Meal logged successfully", created));
    }

    @DeleteMapping("/logs/{id}")
    public ResponseEntity<ApiResponse<String>> deleteMeal(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable("id") Long id) {
        nutritionService.deleteMeal(userDetails.getUsername(), id);
        return ResponseEntity.ok(ApiResponse.success("Meal deleted", "Deleted"));
    }
}
