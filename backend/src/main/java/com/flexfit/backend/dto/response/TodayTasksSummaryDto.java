package com.flexfit.backend.dto.response;

import java.util.ArrayList;
import java.util.List;

public class TodayTasksSummaryDto {

    private TaskItemDto workoutTask;
    private List<TaskItemDto> mealTasks = new ArrayList<>();
    private List<TaskItemDto> allTasks = new ArrayList<>();
    private long pointsEarnedToday;
    private long totalPossiblePointsToday = 65;
    private int completedTasksCount;
    private int totalTasksCount = 5;
    private int progressPercent;

    public TodayTasksSummaryDto() {
    }

    public TaskItemDto getWorkoutTask() {
        return workoutTask;
    }

    public void setWorkoutTask(TaskItemDto workoutTask) {
        this.workoutTask = workoutTask;
    }

    public List<TaskItemDto> getMealTasks() {
        return mealTasks;
    }

    public void setMealTasks(List<TaskItemDto> mealTasks) {
        this.mealTasks = mealTasks;
    }

    public List<TaskItemDto> getAllTasks() {
        return allTasks;
    }

    public void setAllTasks(List<TaskItemDto> allTasks) {
        this.allTasks = allTasks;
    }

    public long getPointsEarnedToday() {
        return pointsEarnedToday;
    }

    public void setPointsEarnedToday(long pointsEarnedToday) {
        this.pointsEarnedToday = pointsEarnedToday;
    }

    public long getTotalPossiblePointsToday() {
        return totalPossiblePointsToday;
    }

    public void setTotalPossiblePointsToday(long totalPossiblePointsToday) {
        this.totalPossiblePointsToday = totalPossiblePointsToday;
    }

    public int getCompletedTasksCount() {
        return completedTasksCount;
    }

    public void setCompletedTasksCount(int completedTasksCount) {
        this.completedTasksCount = completedTasksCount;
    }

    public int getTotalTasksCount() {
        return totalTasksCount;
    }

    public void setTotalTasksCount(int totalTasksCount) {
        this.totalTasksCount = totalTasksCount;
    }

    public int getProgressPercent() {
        return progressPercent;
    }

    public void setProgressPercent(int progressPercent) {
        this.progressPercent = progressPercent;
    }
}
