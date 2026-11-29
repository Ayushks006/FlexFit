package com.flexfit.backend.dto.response;

import java.util.List;

public class ChallengesOverviewDto {
    private long totalPoints;
    private long challengePoints;
    private long taskPoints;
    private int activeCount;
    private int completedCount;
    private int availableCount;
    private List<ChallengeViewDto> challenges;

    public ChallengesOverviewDto() {
    }

    public long getTotalPoints() {
        return totalPoints;
    }

    public void setTotalPoints(long totalPoints) {
        this.totalPoints = totalPoints;
    }

    public long getChallengePoints() {
        return challengePoints;
    }

    public void setChallengePoints(long challengePoints) {
        this.challengePoints = challengePoints;
    }

    public long getTaskPoints() {
        return taskPoints;
    }

    public void setTaskPoints(long taskPoints) {
        this.taskPoints = taskPoints;
    }

    public int getActiveCount() {
        return activeCount;
    }

    public void setActiveCount(int activeCount) {
        this.activeCount = activeCount;
    }

    public int getCompletedCount() {
        return completedCount;
    }

    public void setCompletedCount(int completedCount) {
        this.completedCount = completedCount;
    }

    public int getAvailableCount() {
        return availableCount;
    }

    public void setAvailableCount(int availableCount) {
        this.availableCount = availableCount;
    }

    public List<ChallengeViewDto> getChallenges() {
        return challenges;
    }

    public void setChallenges(List<ChallengeViewDto> challenges) {
        this.challenges = challenges;
    }
}
