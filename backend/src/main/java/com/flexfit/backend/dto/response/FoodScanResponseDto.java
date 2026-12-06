package com.flexfit.backend.dto.response;

import java.util.ArrayList;
import java.util.List;

public class FoodScanResponseDto {
    private boolean success;
    private boolean mlServiceAvailable;
    private List<FoodScanCandidateDto> candidates = new ArrayList<>();
    private boolean lowConfidence;
    private String message;
    private String modelName;
    private Double inferenceTimeMs;
    private String disclaimer;

    public FoodScanResponseDto() {
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public boolean isMlServiceAvailable() {
        return mlServiceAvailable;
    }

    public void setMlServiceAvailable(boolean mlServiceAvailable) {
        this.mlServiceAvailable = mlServiceAvailable;
    }

    public List<FoodScanCandidateDto> getCandidates() {
        return candidates;
    }

    public void setCandidates(List<FoodScanCandidateDto> candidates) {
        this.candidates = candidates;
    }

    public boolean isLowConfidence() {
        return lowConfidence;
    }

    public void setLowConfidence(boolean lowConfidence) {
        this.lowConfidence = lowConfidence;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public Double getInferenceTimeMs() {
        return inferenceTimeMs;
    }

    public void setInferenceTimeMs(Double inferenceTimeMs) {
        this.inferenceTimeMs = inferenceTimeMs;
    }

    public String getDisclaimer() {
        return disclaimer;
    }

    public void setDisclaimer(String disclaimer) {
        this.disclaimer = disclaimer;
    }
}
