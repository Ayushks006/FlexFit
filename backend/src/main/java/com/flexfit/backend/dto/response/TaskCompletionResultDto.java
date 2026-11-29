package com.flexfit.backend.dto.response;

public class TaskCompletionResultDto {

    private String taskType;
    private String taskTitle;
    private int pointsAwarded;
    private boolean duplicate;
    private String message;
    private long pointsEarnedToday;
    private long totalPoints;

    public TaskCompletionResultDto() {
    }

    public TaskCompletionResultDto(String taskType, String taskTitle, int pointsAwarded,
                                   boolean duplicate, String message, long pointsEarnedToday,
                                   long totalPoints) {
        this.taskType = taskType;
        this.taskTitle = taskTitle;
        this.pointsAwarded = pointsAwarded;
        this.duplicate = duplicate;
        this.message = message;
        this.pointsEarnedToday = pointsEarnedToday;
        this.totalPoints = totalPoints;
    }

    public String getTaskType() {
        return taskType;
    }

    public void setTaskType(String taskType) {
        this.taskType = taskType;
    }

    public String getTaskTitle() {
        return taskTitle;
    }

    public void setTaskTitle(String taskTitle) {
        this.taskTitle = taskTitle;
    }

    public int getPointsAwarded() {
        return pointsAwarded;
    }

    public void setPointsAwarded(int pointsAwarded) {
        this.pointsAwarded = pointsAwarded;
    }

    public boolean isDuplicate() {
        return duplicate;
    }

    public void setDuplicate(boolean duplicate) {
        this.duplicate = duplicate;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public long getPointsEarnedToday() {
        return pointsEarnedToday;
    }

    public void setPointsEarnedToday(long pointsEarnedToday) {
        this.pointsEarnedToday = pointsEarnedToday;
    }

    public long getTotalPoints() {
        return totalPoints;
    }

    public void setTotalPoints(long totalPoints) {
        this.totalPoints = totalPoints;
    }
}
