package com.flexfit.backend.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class CoachOverviewDto {

    private LocalDate generatedDate;
    private String recommendationSource;
    private String disclaimer;
    private List<String> dailyInsights = new ArrayList<>();
    private List<String> workoutRecommendations = new ArrayList<>();
    private List<String> nutritionRecommendations = new ArrayList<>();
    private List<String> recoverySuggestions = new ArrayList<>();
    private WeeklyProgressDto weeklyProgress = new WeeklyProgressDto();
    private DataAvailabilityDto dataAvailability = new DataAvailabilityDto();
    private List<BonusTaskDto> bonusTasks = new ArrayList<>();
    private boolean mlEnrichmentAvailable;
    private String mlModelName;
    private String mlStatusMessage;
    private List<MlCoachInsightsResponse.InsightItem> mlInsights = new ArrayList<>();
    private List<MlCoachInsightsResponse.RecommendationItem> mlRecommendations = new ArrayList<>();

    public LocalDate getGeneratedDate() {
        return generatedDate;
    }

    public void setGeneratedDate(LocalDate generatedDate) {
        this.generatedDate = generatedDate;
    }

    public String getRecommendationSource() {
        return recommendationSource;
    }

    public void setRecommendationSource(String recommendationSource) {
        this.recommendationSource = recommendationSource;
    }

    public String getDisclaimer() {
        return disclaimer;
    }

    public void setDisclaimer(String disclaimer) {
        this.disclaimer = disclaimer;
    }

    public List<String> getDailyInsights() {
        return dailyInsights;
    }

    public void setDailyInsights(List<String> dailyInsights) {
        this.dailyInsights = dailyInsights;
    }

    public List<String> getWorkoutRecommendations() {
        return workoutRecommendations;
    }

    public void setWorkoutRecommendations(List<String> workoutRecommendations) {
        this.workoutRecommendations = workoutRecommendations;
    }

    public List<String> getNutritionRecommendations() {
        return nutritionRecommendations;
    }

    public void setNutritionRecommendations(List<String> nutritionRecommendations) {
        this.nutritionRecommendations = nutritionRecommendations;
    }

    public List<String> getRecoverySuggestions() {
        return recoverySuggestions;
    }

    public void setRecoverySuggestions(List<String> recoverySuggestions) {
        this.recoverySuggestions = recoverySuggestions;
    }

    public WeeklyProgressDto getWeeklyProgress() {
        return weeklyProgress;
    }

    public void setWeeklyProgress(WeeklyProgressDto weeklyProgress) {
        this.weeklyProgress = weeklyProgress;
    }

    public DataAvailabilityDto getDataAvailability() {
        return dataAvailability;
    }

    public void setDataAvailability(DataAvailabilityDto dataAvailability) {
        this.dataAvailability = dataAvailability;
    }

    public List<BonusTaskDto> getBonusTasks() {
        return bonusTasks;
    }

    public void setBonusTasks(List<BonusTaskDto> bonusTasks) {
        this.bonusTasks = bonusTasks;
    }

    public boolean isMlEnrichmentAvailable() {
        return mlEnrichmentAvailable;
    }

    public void setMlEnrichmentAvailable(boolean mlEnrichmentAvailable) {
        this.mlEnrichmentAvailable = mlEnrichmentAvailable;
    }

    public String getMlModelName() {
        return mlModelName;
    }

    public void setMlModelName(String mlModelName) {
        this.mlModelName = mlModelName;
    }

    public String getMlStatusMessage() {
        return mlStatusMessage;
    }

    public void setMlStatusMessage(String mlStatusMessage) {
        this.mlStatusMessage = mlStatusMessage;
    }

    public List<MlCoachInsightsResponse.InsightItem> getMlInsights() {
        return mlInsights;
    }

    public void setMlInsights(List<MlCoachInsightsResponse.InsightItem> mlInsights) {
        this.mlInsights = mlInsights != null ? mlInsights : new ArrayList<>();
    }

    public List<MlCoachInsightsResponse.RecommendationItem> getMlRecommendations() {
        return mlRecommendations;
    }

    public void setMlRecommendations(List<MlCoachInsightsResponse.RecommendationItem> mlRecommendations) {
        this.mlRecommendations = mlRecommendations != null ? mlRecommendations : new ArrayList<>();
    }

    public static class WeeklyProgressDto {
        private int workoutsCompleted;
        private int activeWorkoutMinutes;
        private int caloriesBurned;
        private int consecutiveActiveDays;
        private int daysWithNutritionLogs;
        private Integer averageDailyCalories;
        private BigDecimal averageDailyProteinG;
        private int coreTasksCompletedThisWeek;
        private boolean hasWorkoutHistory;
        private boolean hasNutritionHistory;

        public int getWorkoutsCompleted() {
            return workoutsCompleted;
        }

        public void setWorkoutsCompleted(int workoutsCompleted) {
            this.workoutsCompleted = workoutsCompleted;
        }

        public int getActiveWorkoutMinutes() {
            return activeWorkoutMinutes;
        }

        public void setActiveWorkoutMinutes(int activeWorkoutMinutes) {
            this.activeWorkoutMinutes = activeWorkoutMinutes;
        }

        public int getCaloriesBurned() {
            return caloriesBurned;
        }

        public void setCaloriesBurned(int caloriesBurned) {
            this.caloriesBurned = caloriesBurned;
        }

        public int getConsecutiveActiveDays() {
            return consecutiveActiveDays;
        }

        public void setConsecutiveActiveDays(int consecutiveActiveDays) {
            this.consecutiveActiveDays = consecutiveActiveDays;
        }

        public int getDaysWithNutritionLogs() {
            return daysWithNutritionLogs;
        }

        public void setDaysWithNutritionLogs(int daysWithNutritionLogs) {
            this.daysWithNutritionLogs = daysWithNutritionLogs;
        }

        public Integer getAverageDailyCalories() {
            return averageDailyCalories;
        }

        public void setAverageDailyCalories(Integer averageDailyCalories) {
            this.averageDailyCalories = averageDailyCalories;
        }

        public BigDecimal getAverageDailyProteinG() {
            return averageDailyProteinG;
        }

        public void setAverageDailyProteinG(BigDecimal averageDailyProteinG) {
            this.averageDailyProteinG = averageDailyProteinG;
        }

        public int getCoreTasksCompletedThisWeek() {
            return coreTasksCompletedThisWeek;
        }

        public void setCoreTasksCompletedThisWeek(int coreTasksCompletedThisWeek) {
            this.coreTasksCompletedThisWeek = coreTasksCompletedThisWeek;
        }

        public boolean isHasWorkoutHistory() {
            return hasWorkoutHistory;
        }

        public void setHasWorkoutHistory(boolean hasWorkoutHistory) {
            this.hasWorkoutHistory = hasWorkoutHistory;
        }

        public boolean isHasNutritionHistory() {
            return hasNutritionHistory;
        }

        public void setHasNutritionHistory(boolean hasNutritionHistory) {
            this.hasNutritionHistory = hasNutritionHistory;
        }
    }

    public static class DataAvailabilityDto {
        private boolean profileComplete;
        private boolean hasWorkoutHistory;
        private boolean hasNutritionHistory;
        private boolean hasTaskHistory;
        private boolean hasInjuriesRecorded;
        private List<String> notes = new ArrayList<>();

        public boolean isProfileComplete() {
            return profileComplete;
        }

        public void setProfileComplete(boolean profileComplete) {
            this.profileComplete = profileComplete;
        }

        public boolean isHasWorkoutHistory() {
            return hasWorkoutHistory;
        }

        public void setHasWorkoutHistory(boolean hasWorkoutHistory) {
            this.hasWorkoutHistory = hasWorkoutHistory;
        }

        public boolean isHasNutritionHistory() {
            return hasNutritionHistory;
        }

        public void setHasNutritionHistory(boolean hasNutritionHistory) {
            this.hasNutritionHistory = hasNutritionHistory;
        }

        public boolean isHasTaskHistory() {
            return hasTaskHistory;
        }

        public void setHasTaskHistory(boolean hasTaskHistory) {
            this.hasTaskHistory = hasTaskHistory;
        }

        public boolean isHasInjuriesRecorded() {
            return hasInjuriesRecorded;
        }

        public void setHasInjuriesRecorded(boolean hasInjuriesRecorded) {
            this.hasInjuriesRecorded = hasInjuriesRecorded;
        }

        public List<String> getNotes() {
            return notes;
        }

        public void setNotes(List<String> notes) {
            this.notes = notes;
        }
    }
}
