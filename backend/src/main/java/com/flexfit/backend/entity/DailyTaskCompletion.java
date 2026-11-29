package com.flexfit.backend.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "daily_task_completions",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_user_date_task", columnNames = {"user_id", "task_date", "task_type"})
        },
        indexes = {
                @Index(name = "idx_daily_tasks_user_date", columnList = "user_id, task_date"),
                @Index(name = "idx_daily_tasks_user_id", columnList = "user_id")
        }
)
public class DailyTaskCompletion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @NotNull
    @Column(name = "task_date", nullable = false)
    private LocalDate taskDate;

    @NotBlank
    @Size(max = 30)
    @Column(name = "task_type", nullable = false, length = 30)
    private String taskType;

    @NotBlank
    @Size(max = 120)
    @Column(name = "task_title", nullable = false, length = 120)
    private String taskTitle;

    @NotNull
    @Min(0)
    @Column(name = "points_awarded", nullable = false)
    private Integer pointsAwarded = 0;

    @Column(name = "reference_id")
    private Long referenceId;

    @NotNull
    @Column(name = "completed_at", nullable = false)
    private LocalDateTime completedAt;

    public DailyTaskCompletion() {
    }

    public DailyTaskCompletion(User user, LocalDate taskDate, String taskType, String taskTitle,
                               Integer pointsAwarded, Long referenceId) {
        this.user = user;
        this.taskDate = taskDate;
        this.taskType = taskType;
        this.taskTitle = taskTitle;
        this.pointsAwarded = pointsAwarded;
        this.referenceId = referenceId;
        this.completedAt = LocalDateTime.now();
    }

    @PrePersist
    protected void onCreate() {
        if (this.completedAt == null) {
            this.completedAt = LocalDateTime.now();
        }
        if (this.taskDate == null) {
            this.taskDate = LocalDate.now();
        }
        if (this.pointsAwarded == null) {
            this.pointsAwarded = 0;
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public LocalDate getTaskDate() {
        return taskDate;
    }

    public void setTaskDate(LocalDate taskDate) {
        this.taskDate = taskDate;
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

    public Integer getPointsAwarded() {
        return pointsAwarded;
    }

    public void setPointsAwarded(Integer pointsAwarded) {
        this.pointsAwarded = pointsAwarded;
    }

    public Long getReferenceId() {
        return referenceId;
    }

    public void setReferenceId(Long referenceId) {
        this.referenceId = referenceId;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }
}
