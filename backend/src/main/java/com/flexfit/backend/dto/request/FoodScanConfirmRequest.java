package com.flexfit.backend.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;

public class FoodScanConfirmRequest {

    @NotBlank(message = "Please select a food item from the catalog")
    @Size(max = 80, message = "Food ID is invalid")
    private String foodId;

    @NotBlank(message = "Meal category is required")
    @Size(max = 30, message = "Meal category must not exceed 30 characters")
    private String mealType;

    @NotNull(message = "Serving quantity is required")
    @DecimalMin(value = "0.25", message = "Serving quantity must be at least 0.25")
    @DecimalMax(value = "10.00", message = "Serving quantity must not exceed 10")
    private BigDecimal servingMultiplier = BigDecimal.ONE;

    @PastOrPresent(message = "Logged date cannot be in the future")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate loggedDate;

    @Size(max = 80, message = "Submission ID must not exceed 80 characters")
    private String submissionId;

    public FoodScanConfirmRequest() {
    }

    public String getFoodId() {
        return foodId;
    }

    public void setFoodId(String foodId) {
        this.foodId = foodId;
    }

    public String getMealType() {
        return mealType;
    }

    public void setMealType(String mealType) {
        this.mealType = mealType;
    }

    public BigDecimal getServingMultiplier() {
        return servingMultiplier;
    }

    public void setServingMultiplier(BigDecimal servingMultiplier) {
        this.servingMultiplier = servingMultiplier;
    }

    public LocalDate getLoggedDate() {
        return loggedDate;
    }

    public void setLoggedDate(LocalDate loggedDate) {
        this.loggedDate = loggedDate;
    }

    public String getSubmissionId() {
        return submissionId;
    }

    public void setSubmissionId(String submissionId) {
        this.submissionId = submissionId;
    }
}
