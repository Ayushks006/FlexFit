package com.flexfit.backend.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MlCoachInsightsResponse {

    @JsonProperty("success")
    private boolean success;

    @JsonProperty("insights")
    private List<InsightItem> insights;

    @JsonProperty("recommendations")
    private List<RecommendationItem> recommendations;

    @JsonProperty("model_name")
    private String modelName;

    @JsonProperty("disclaimer")
    private String disclaimer;

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public List<InsightItem> getInsights() {
        return insights;
    }

    public void setInsights(List<InsightItem> insights) {
        this.insights = insights;
    }

    public List<RecommendationItem> getRecommendations() {
        return recommendations;
    }

    public void setRecommendations(List<RecommendationItem> recommendations) {
        this.recommendations = recommendations;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getDisclaimer() {
        return disclaimer;
    }

    public void setDisclaimer(String disclaimer) {
        this.disclaimer = disclaimer;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class InsightItem {
        private String category;
        private String title;
        private String detail;
        private String priority;

        public String getCategory() {
            return category;
        }

        public void setCategory(String category) {
            this.category = category;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getDetail() {
            return detail;
        }

        public void setDetail(String detail) {
            this.detail = detail;
        }

        public String getPriority() {
            return priority;
        }

        public void setPriority(String priority) {
            this.priority = priority;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RecommendationItem {
        private String category;
        private String title;
        private String explanation;
        private String priority;

        public String getCategory() {
            return category;
        }

        public void setCategory(String category) {
            this.category = category;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getExplanation() {
            return explanation;
        }

        public void setExplanation(String explanation) {
            this.explanation = explanation;
        }

        public String getPriority() {
            return priority;
        }

        public void setPriority(String priority) {
            this.priority = priority;
        }
    }
}
