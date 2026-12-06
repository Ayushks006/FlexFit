package com.flexfit.backend.dto.response;

import java.time.LocalDateTime;

public class BonusTaskDto {

    private Long id;
    private String taskKey;
    private String title;
    private String category;
    private String rationale;
    private boolean completed;
    private LocalDateTime completedAt;
    private int pointsAwarded = 0;

    public BonusTaskDto() {
    }

    public BonusTaskDto(Long id, String taskKey, String title, String category, String rationale,
                        boolean completed, LocalDateTime completedAt) {
        this.id = id;
        this.taskKey = taskKey;
        this.title = title;
        this.category = category;
        this.rationale = rationale;
        this.completed = completed;
        this.completedAt = completedAt;
        this.pointsAwarded = 0;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTaskKey() {
        return taskKey;
    }

    public void setTaskKey(String taskKey) {
        this.taskKey = taskKey;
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

    public String getRationale() {
        return rationale;
    }

    public void setRationale(String rationale) {
        this.rationale = rationale;
    }

    public boolean isCompleted() {
        return completed;
    }

    public void setCompleted(boolean completed) {
        this.completed = completed;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public int getPointsAwarded() {
        return pointsAwarded;
    }

    public void setPointsAwarded(int pointsAwarded) {
        this.pointsAwarded = 0;
    }
}
