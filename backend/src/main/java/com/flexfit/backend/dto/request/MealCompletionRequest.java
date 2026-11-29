package com.flexfit.backend.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public class MealCompletionRequest {

    @NotBlank(message = "Meal type is required (Breakfast, Lunch, Dinner, Snacks)")
    private String mealType;

    @NotBlank(message = "Meal name is required")
    private String mealName;

    @NotNull(message = "Calories are required")
    private Integer calories;

    private BigDecimal proteinG = BigDecimal.ZERO;
    private BigDecimal carbsG = BigDecimal.ZERO;
    private BigDecimal fatsG = BigDecimal.ZERO;

    @AssertTrue(message = "You must confirm that you consumed this meal")
    private Boolean confirmed;

    public MealCompletionRequest() {
    }

    public MealCompletionRequest(String mealType, String mealName, Integer calories,
                                 BigDecimal proteinG, BigDecimal carbsG, BigDecimal fatsG,
                                 Boolean confirmed) {
        this.mealType = mealType;
        this.mealName = mealName;
        this.calories = calories;
        this.proteinG = proteinG;
        this.carbsG = carbsG;
        this.fatsG = fatsG;
        this.confirmed = confirmed;
    }

    public String getMealType() {
        return mealType;
    }

    public void setMealType(String mealType) {
        this.mealType = mealType;
    }

    public String getMealName() {
        return mealName;
    }

    public void setMealName(String mealName) {
        this.mealName = mealName;
    }

    public Integer getCalories() {
        return calories;
    }

    public void setCalories(Integer calories) {
        this.calories = calories;
    }

    public BigDecimal getProteinG() {
        return proteinG;
    }

    public void setProteinG(BigDecimal proteinG) {
        this.proteinG = proteinG;
    }

    public BigDecimal getCarbsG() {
        return carbsG;
    }

    public void setCarbsG(BigDecimal carbsG) {
        this.carbsG = carbsG;
    }

    public BigDecimal getFatsG() {
        return fatsG;
    }

    public void setFatsG(BigDecimal fatsG) {
        this.fatsG = fatsG;
    }

    public Boolean getConfirmed() {
        return confirmed;
    }

    public void setConfirmed(Boolean confirmed) {
        this.confirmed = confirmed;
    }
}
