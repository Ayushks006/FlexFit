package com.flexfit.backend.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public class MealCompletionRequest {

    @NotBlank(message = "Meal type is required (Breakfast, Lunch, Dinner, Snacks)")
    @Size(max = 30, message = "Meal type must not exceed 30 characters")
    private String mealType;

    @NotBlank(message = "Meal name is required")
    @Size(max = 120, message = "Meal name must not exceed 120 characters")
    private String mealName;

    @NotNull(message = "Calories are required")
    @Min(value = 0, message = "Calories cannot be negative")
    @Max(value = 5000, message = "Calories must not exceed 5000")
    private Integer calories;

    @DecimalMin(value = "0.0", message = "Protein cannot be negative")
    @DecimalMax(value = "500.0", message = "Protein must not exceed 500g")
    private BigDecimal proteinG = BigDecimal.ZERO;

    @DecimalMin(value = "0.0", message = "Carbohydrates cannot be negative")
    @DecimalMax(value = "1000.0", message = "Carbohydrates must not exceed 1000g")
    private BigDecimal carbsG = BigDecimal.ZERO;

    @DecimalMin(value = "0.0", message = "Fats cannot be negative")
    @DecimalMax(value = "500.0", message = "Fats must not exceed 500g")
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
