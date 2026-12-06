package com.flexfit.backend.controller;

import com.flexfit.backend.dto.request.WorkoutLogRequest;
import com.flexfit.backend.dto.response.ApiResponse;
import com.flexfit.backend.dto.response.RecommendedWorkoutDto;
import com.flexfit.backend.dto.response.TaskCompletionResultDto;
import com.flexfit.backend.dto.response.WorkoutChallengeGeneratorDto;
import com.flexfit.backend.dto.response.WorkoutLogDto;
import com.flexfit.backend.dto.response.WorkoutSummaryDto;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.WorkoutAndChallengeGeneratorService;
import com.flexfit.backend.service.WorkoutService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/workouts")
public class WorkoutController {

    private final WorkoutService workoutService;
    private final DailyTaskService dailyTaskService;
    private final WorkoutAndChallengeGeneratorService generatorService;

    public WorkoutController(WorkoutService workoutService, DailyTaskService dailyTaskService) {
        this(workoutService, dailyTaskService, null);
    }

    @Autowired
    public WorkoutController(WorkoutService workoutService,
                             DailyTaskService dailyTaskService,
                             WorkoutAndChallengeGeneratorService generatorService) {
        this.workoutService = workoutService;
        this.dailyTaskService = dailyTaskService;
        this.generatorService = generatorService;
    }

    @GetMapping("/generator")
    public ResponseEntity<ApiResponse<WorkoutChallengeGeneratorDto>> getWorkoutAndChallengeGenerator(
            @AuthenticationPrincipal UserDetails userDetails) {
        WorkoutChallengeGeneratorDto generated = generatorService.generateForUser(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success("Workout and challenge suggestions generated", generated));
    }

    @PostMapping("/complete-recommended")
    public ResponseEntity<ApiResponse<TaskCompletionResultDto>> completeRecommended(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody(required = false) WorkoutLogRequest request) {
        String title = request != null ? request.getTitle() : null;
        String type = request != null ? request.getWorkoutType() : null;
        Integer duration = request != null ? request.getDurationMin() : null;
        Integer calories = request != null ? request.getCaloriesBurned() : null;
        String verificationMethod = request != null ? request.getVerificationMethod() : null;
        String verificationSummary = request != null ? request.getVerificationSummary() : null;

        TaskCompletionResultDto result = dailyTaskService.completeRecommendedWorkout(
                userDetails.getUsername(), title, type, duration, calories, verificationMethod, verificationSummary);
        return ResponseEntity.ok(ApiResponse.success(result.getMessage(), result));
    }

    @GetMapping("/recommendations")
    public ResponseEntity<ApiResponse<List<RecommendedWorkoutDto>>> getRecommendations(
            @AuthenticationPrincipal UserDetails userDetails) {
        List<RecommendedWorkoutDto> recommendations = workoutService.getRecommendationsForUser(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success("Workout recommendations generated", recommendations));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> getWorkouts(
            @AuthenticationPrincipal UserDetails userDetails) {
        WorkoutService.WorkoutOverview overview = workoutService.getWorkoutOverview(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success("Workout history retrieved", Map.of(
                "summary", overview.summary(),
                "history", overview.history()
        )));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<WorkoutLogDto>> logWorkout(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody WorkoutLogRequest request) {
        WorkoutLogDto created = workoutService.logWorkout(userDetails.getUsername(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Workout logged successfully", created));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<String>> deleteWorkout(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable("id") Long id) {
        workoutService.deleteWorkout(userDetails.getUsername(), id);
        return ResponseEntity.ok(ApiResponse.success("Workout deleted", "Deleted"));
    }
}
