package com.flexfit.backend.dto.response;

import java.time.LocalDateTime;

public class TaskItemDto {

    private String taskType; // WORKOUT, BREAKFAST, LUNCH, DINNER, SNACKS
    private String title;
    private String category;
    private String details;
    private int calories;
    private int proteinG;
    private int carbsG;
    private int fatsG;
    private int points;
    private boolean completed;
    private int pointsAwarded;
    private String status; // Pending, Completed, Points Earned
    private LocalDateTime completedAt;

    public TaskItemDto() {
    }

    public TaskItemDto(String taskType, String title, String category, String details,
                       int calories, int points, boolean completed, int pointsAwarded,
                       LocalDateTime completedAt) {
        this.taskType = taskType;
        this.title = title;
        this.category = category;
        this.details = details;
        this.calories = calories;
        this.points = points;
        this.completed = completed;
        this.pointsAwarded = pointsAwarded;
        this.status = completed ? "Completed" : "Pending";
        this.completedAt = completedAt;
    }

    public String getTaskType() {
        return taskType;
    }

    public void setTaskType(String taskType) {
        this.taskType = taskType;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getDetails() {
        return details;
    }

    public void setDetails(String details) {
        this.details = details;
    }

    public int getCalories() {
        return calories;
    }

    public void setCalories(int calories) {
        this.calories = calories;
    }

    public int getProteinG() {
        return proteinG;
    }

    public void setProteinG(int proteinG) {
        this.proteinG = proteinG;
    }

    public int getCarbsG() {
        return carbsG;
    }

    public void setCarbsG(int carbsG) {
        this.carbsG = carbsG;
    }

    public int getFatsG() {
        return fatsG;
    }

    public void setFatsG(int fatsG) {
        this.fatsG = fatsG;
    }

    public int getPoints() {
        return points;
    }

    public void setPoints(int points) {
        this.points = points;
    }

    public boolean isCompleted() {
        return completed;
    }

    public void setCompleted(boolean completed) {
        this.completed = completed;
        this.status = completed ? "Completed" : "Pending";
    }

    public int getPointsAwarded() {
        return pointsAwarded;
    }

    public void setPointsAwarded(int pointsAwarded) {
        this.pointsAwarded = pointsAwarded;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }
}
