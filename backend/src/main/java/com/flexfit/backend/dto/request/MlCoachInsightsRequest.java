package com.flexfit.backend.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.List;

/**
 * Anonymized numeric and categorical fitness metrics sent to the local FastAPI coach endpoint.
 * Never includes PII such as usernames, emails, names, user IDs, or authentication credentials.
 */
public class MlCoachInsightsRequest {

    @JsonProperty("fitness_goal")
    private String fitnessGoal;

    @JsonProperty("experience_level")
    private String experienceLevel;

    @JsonProperty("workout_location")
    private String workoutLocation;

    @JsonProperty("diet_preference")
    private String dietPreference;

    @JsonProperty("age_bracket")
    private String ageBracket;

    @JsonProperty("workouts_completed_7d")
    private int workoutsCompleted7d;

    @JsonProperty("active_workout_minutes_7d")
    private int activeWorkoutMinutes7d;

    @JsonProperty("calories_burned_7d")
    private int caloriesBurned7d;

    @JsonProperty("consecutive_active_days")
    private int consecutiveActiveDays;

    @JsonProperty("days_with_nutrition_logs_7d")
    private int daysWithNutritionLogs7d;

    @JsonProperty("average_daily_calories")
    private Integer averageDailyCalories;

    @JsonProperty("target_calories")
    private Integer targetCalories;

    @JsonProperty("average_daily_protein_g")
    private Double averageDailyProteinG;

    @JsonProperty("target_protein_g")
    private Double targetProteinG;

    @JsonProperty("core_tasks_completed_7d")
    private int coreTasksCompleted7d;

    @JsonProperty("preferred_workout_duration_min")
    private Integer preferredWorkoutDurationMin;

    @JsonProperty("limitations")
    private List<String> limitations = new ArrayList<>();

    public String getFitnessGoal() {
        return fitnessGoal;
    }

    public void setFitnessGoal(String fitnessGoal) {
        this.fitnessGoal = fitnessGoal;
    }

    public String getExperienceLevel() {
        return experienceLevel;
    }

    public void setExperienceLevel(String experienceLevel) {
        this.experienceLevel = experienceLevel;
    }

    public String getWorkoutLocation() {
        return workoutLocation;
    }

    public void setWorkoutLocation(String workoutLocation) {
        this.workoutLocation = workoutLocation;
    }

    public String getDietPreference() {
        return dietPreference;
    }

    public void setDietPreference(String dietPreference) {
        this.dietPreference = dietPreference;
    }

    public String getAgeBracket() {
        return ageBracket;
    }

    public void setAgeBracket(String ageBracket) {
        this.ageBracket = ageBracket;
    }

    public int getWorkoutsCompleted7d() {
        return workoutsCompleted7d;
    }

    public void setWorkoutsCompleted7d(int workoutsCompleted7d) {
        this.workoutsCompleted7d = workoutsCompleted7d;
    }

    public int getActiveWorkoutMinutes7d() {
        return activeWorkoutMinutes7d;
    }

    public void setActiveWorkoutMinutes7d(int activeWorkoutMinutes7d) {
        this.activeWorkoutMinutes7d = activeWorkoutMinutes7d;
    }

    public int getCaloriesBurned7d() {
        return caloriesBurned7d;
    }

    public void setCaloriesBurned7d(int caloriesBurned7d) {
        this.caloriesBurned7d = caloriesBurned7d;
    }

    public int getConsecutiveActiveDays() {
        return consecutiveActiveDays;
    }

    public void setConsecutiveActiveDays(int consecutiveActiveDays) {
        this.consecutiveActiveDays = consecutiveActiveDays;
    }

    public int getDaysWithNutritionLogs7d() {
        return daysWithNutritionLogs7d;
    }

    public void setDaysWithNutritionLogs7d(int daysWithNutritionLogs7d) {
        this.daysWithNutritionLogs7d = daysWithNutritionLogs7d;
    }

    public Integer getAverageDailyCalories() {
        return averageDailyCalories;
    }

    public void setAverageDailyCalories(Integer averageDailyCalories) {
        this.averageDailyCalories = averageDailyCalories;
    }

    public Integer getTargetCalories() {
        return targetCalories;
    }

    public void setTargetCalories(Integer targetCalories) {
        this.targetCalories = targetCalories;
    }

    public Double getAverageDailyProteinG() {
        return averageDailyProteinG;
    }

    public void setAverageDailyProteinG(Double averageDailyProteinG) {
        this.averageDailyProteinG = averageDailyProteinG;
    }

    public Double getTargetProteinG() {
        return targetProteinG;
    }

    public void setTargetProteinG(Double targetProteinG) {
        this.targetProteinG = targetProteinG;
    }

    public int getCoreTasksCompleted7d() {
        return coreTasksCompleted7d;
    }

    public void setCoreTasksCompleted7d(int coreTasksCompleted7d) {
        this.coreTasksCompleted7d = coreTasksCompleted7d;
    }

    public Integer getPreferredWorkoutDurationMin() {
        return preferredWorkoutDurationMin;
    }

    public void setPreferredWorkoutDurationMin(Integer preferredWorkoutDurationMin) {
        this.preferredWorkoutDurationMin = preferredWorkoutDurationMin;
    }

    public List<String> getLimitations() {
        return limitations;
    }

    public void setLimitations(List<String> limitations) {
        this.limitations = limitations != null ? limitations : new ArrayList<>();
    }
}
