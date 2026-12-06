package com.flexfit.backend.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "daily_meal_replacements",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_user_date_meal_slot", columnNames = {"user_id", "replacement_date", "meal_slot"})
        },
        indexes = {
                @Index(name = "idx_meal_replacements_user_date", columnList = "user_id, replacement_date")
        }
)
public class DailyMealReplacement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @NotNull
    @Column(name = "replacement_date", nullable = false)
    private LocalDate replacementDate;

    @NotBlank
    @Size(max = 20)
    @Column(name = "meal_slot", nullable = false, length = 20)
    private String mealSlot;

    @NotBlank
    @Size(max = 120)
    @Column(name = "meal_name", nullable = false, length = 120)
    private String mealName;

    @NotBlank
    @Size(max = 30)
    @Column(name = "category", nullable = false, length = 30)
    private String category;

    @Size(max = 80)
    @Column(name = "serving_size", length = 80)
    private String servingSize;

    @NotNull
    @Min(0)
    @Column(name = "calories", nullable = false)
    private Integer calories;

    @NotNull
    @Min(0)
    @Column(name = "protein_g", nullable = false)
    private Integer proteinG;

    @NotNull
    @Min(0)
    @Column(name = "carbs_g", nullable = false)
    private Integer carbsG;

    @NotNull
    @Min(0)
    @Column(name = "fats_g", nullable = false)
    private Integer fatsG;

    @Size(max = 255)
    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public DailyMealReplacement() {
    }

    @PrePersist
    @PreUpdate
    protected void onSave() {
        this.updatedAt = LocalDateTime.now();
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

    public LocalDate getReplacementDate() {
        return replacementDate;
    }

    public void setReplacementDate(LocalDate replacementDate) {
        this.replacementDate = replacementDate;
    }

    public String getMealSlot() {
        return mealSlot;
    }

    public void setMealSlot(String mealSlot) {
        this.mealSlot = mealSlot;
    }

    public String getMealName() {
        return mealName;
    }

    public void setMealName(String mealName) {
        this.mealName = mealName;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getServingSize() {
        return servingSize;
    }

    public void setServingSize(String servingSize) {
        this.servingSize = servingSize;
    }

    public Integer getCalories() {
        return calories;
    }

    public void setCalories(Integer calories) {
        this.calories = calories;
    }

    public Integer getProteinG() {
        return proteinG;
    }

    public void setProteinG(Integer proteinG) {
        this.proteinG = proteinG;
    }

    public Integer getCarbsG() {
        return carbsG;
    }

    public void setCarbsG(Integer carbsG) {
        this.carbsG = carbsG;
    }

    public Integer getFatsG() {
        return fatsG;
    }

    public void setFatsG(Integer fatsG) {
        this.fatsG = fatsG;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
