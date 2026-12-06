package com.flexfit.backend.dto.response;

import java.util.ArrayList;
import java.util.List;

public class WorkoutChallengeGeneratorDto {

    private boolean mlEnriched;
    private String summary;
    private List<RecommendedWorkoutDto> generatedWorkouts = new ArrayList<>();
    private List<SuggestedChallengeDto> suggestedChallenges = new ArrayList<>();

    public boolean isMlEnriched() {
        return mlEnriched;
    }

    public void setMlEnriched(boolean mlEnriched) {
        this.mlEnriched = mlEnriched;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public List<RecommendedWorkoutDto> getGeneratedWorkouts() {
        return generatedWorkouts;
    }

    public void setGeneratedWorkouts(List<RecommendedWorkoutDto> generatedWorkouts) {
        this.generatedWorkouts = generatedWorkouts != null ? generatedWorkouts : new ArrayList<>();
    }

    public List<SuggestedChallengeDto> getSuggestedChallenges() {
        return suggestedChallenges;
    }

    public void setSuggestedChallenges(List<SuggestedChallengeDto> suggestedChallenges) {
        this.suggestedChallenges = suggestedChallenges != null ? suggestedChallenges : new ArrayList<>();
    }

    public static class SuggestedChallengeDto {
        private Long id;
        private String title;
        private String description;
        private String category;
        private Integer targetCount;
        private Integer pointsReward;
        private String status;
        private Integer progressCount;
        private Integer progressPercent;
        private String fitReason;
        private boolean recommended;

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public String getCategory() {
            return category;
        }

        public void setCategory(String category) {
            this.category = category;
        }

        public Integer getTargetCount() {
            return targetCount;
        }

        public void setTargetCount(Integer targetCount) {
            this.targetCount = targetCount;
        }

        public Integer getPointsReward() {
            return pointsReward;
        }

        public void setPointsReward(Integer pointsReward) {
            this.pointsReward = pointsReward;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public Integer getProgressCount() {
            return progressCount;
        }

        public void setProgressCount(Integer progressCount) {
            this.progressCount = progressCount;
        }

        public Integer getProgressPercent() {
            return progressPercent;
        }

        public void setProgressPercent(Integer progressPercent) {
            this.progressPercent = progressPercent;
        }

        public String getFitReason() {
            return fitReason;
        }

        public void setFitReason(String fitReason) {
            this.fitReason = fitReason;
        }

        public boolean isRecommended() {
            return recommended;
        }

        public void setRecommended(boolean recommended) {
            this.recommended = recommended;
        }
    }
}
