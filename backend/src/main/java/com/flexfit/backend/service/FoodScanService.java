package com.flexfit.backend.service;

import com.flexfit.backend.dto.request.FoodScanConfirmRequest;
import com.flexfit.backend.dto.request.NutritionLogRequest;
import com.flexfit.backend.dto.response.FoodScanCandidateDto;
import com.flexfit.backend.dto.response.FoodScanResponseDto;
import com.flexfit.backend.dto.response.NutritionLogDto;
import com.flexfit.backend.exception.InvalidRequestException;
import com.flexfit.backend.service.FoodCatalogService.CatalogEntry;
import com.flexfit.backend.service.FoodCatalogService.ServingNutrition;
import com.flexfit.backend.service.MlFoodVisionClient.FastApiPrediction;
import com.flexfit.backend.service.MlFoodVisionClient.FastApiVisionResponse;
import com.flexfit.backend.service.MlFoodVisionClient.MlVisionResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class FoodScanService {

    public static final long MAX_IMAGE_BYTES = 5L * 1024L * 1024L; // 5 MB
    public static final int MAX_IMAGE_DIMENSION = 4096;
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "image/jpeg", "image/jpg", "image/png", "image/webp"
    );
    private static final String DEFAULT_DISCLAIMER =
            "Nutrition values and AI predictions are estimates. Please review and correct before logging.";

    private final MlFoodVisionClient mlFoodVisionClient;
    private final FoodCatalogService foodCatalogService;
    private final NutritionService nutritionService;
    private final Map<String, RecentSubmission> recentSubmissions = new ConcurrentHashMap<>();
    private final Map<String, Object> userConfirmLocks = new ConcurrentHashMap<>();

    public FoodScanService(MlFoodVisionClient mlFoodVisionClient, FoodCatalogService foodCatalogService) {
        this(mlFoodVisionClient, foodCatalogService, null);
    }

    @Autowired
    public FoodScanService(MlFoodVisionClient mlFoodVisionClient,
                           FoodCatalogService foodCatalogService,
                           NutritionService nutritionService) {
        this.mlFoodVisionClient = mlFoodVisionClient;
        this.foodCatalogService = foodCatalogService;
        this.nutritionService = nutritionService;
    }

    public FoodConfirmResult confirmAndLogMeal(String username, FoodScanConfirmRequest request) {
        if (nutritionService == null) {
            throw new InvalidRequestException("Nutrition logging service is unavailable.");
        }
        if (request == null || request.getFoodId() == null || request.getFoodId().isBlank()) {
            throw new InvalidRequestException("Please select a valid food item before confirming.");
        }

        CatalogEntry entry = foodCatalogService.findById(request.getFoodId())
                .orElseThrow(() -> new InvalidRequestException("Selected food item was not found in the catalog."));

        String normalizedCategory = normalizeMealCategory(request.getMealType());
        if (normalizedCategory == null) {
            throw new InvalidRequestException("Meal category must be Breakfast, Lunch, Dinner, or Snacks.");
        }

        BigDecimal multRaw = request.getServingMultiplier();
        if (multRaw == null || multRaw.doubleValue() < 0.25 || multRaw.doubleValue() > 10.0) {
            throw new InvalidRequestException("Serving quantity must be between 0.25 and 10.");
        }
        double multiplier = multRaw.doubleValue();
        LocalDate loggedDate = request.getLoggedDate() != null ? request.getLoggedDate() : LocalDate.now();

        Object lock = userConfirmLocks.computeIfAbsent(username, k -> new Object());
        synchronized (lock) {
            // Prune expired entries & check idempotency key / rapid double-click fingerprint
            Instant now = Instant.now();
            recentSubmissions.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));

            String subId = request.getSubmissionId() != null && !request.getSubmissionId().isBlank()
                    ? username + ":sub:" + request.getSubmissionId().trim()
                    : null;
            String fingerprintKey = username + ":fp:" + entry.id() + ":" + normalizedCategory
                    + ":" + multRaw.stripTrailingZeros().toPlainString() + ":" + loggedDate;

            if (subId != null && recentSubmissions.containsKey(subId)) {
                return new FoodConfirmResult(recentSubmissions.get(subId).log(), true,
                        "This scanned meal was already logged. Duplicate entry prevented.");
            }
            if (recentSubmissions.containsKey(fingerprintKey)) {
                return new FoodConfirmResult(recentSubmissions.get(fingerprintKey).log(), true,
                        "Duplicate submission prevented; meal already logged.");
            }

            // Server-side nutrition recalculation from catalog (never trust client-submitted calories/macros)
            ServingNutrition nutrition = foodCatalogService.calculateServing(entry, multiplier);
            String multSuffix = multiplier == 1.0 ? "" : " (" + multRaw.stripTrailingZeros().toPlainString() + "x)";
            String mealName = entry.displayName() + multSuffix;
            if (mealName.length() > 120) {
                mealName = mealName.substring(0, 120);
            }

            NutritionLogRequest logRequest = new NutritionLogRequest();
            logRequest.setMealName(mealName);
            logRequest.setMealType(normalizedCategory);
            logRequest.setCalories(nutrition.calories());
            logRequest.setProteinG(nutrition.proteinG());
            logRequest.setCarbsG(nutrition.carbsG());
            logRequest.setFatsG(nutrition.fatsG());
            logRequest.setLoggedDate(loggedDate);

            // Reuse existing NutritionService.logMeal() — awards 0 points and does not touch daily_task_completions
            NutritionLogDto saved = nutritionService.logMeal(username, logRequest);

            if (subId != null) {
                recentSubmissions.put(subId, new RecentSubmission(saved, now.plusSeconds(300)));
            }
            recentSubmissions.put(fingerprintKey, new RecentSubmission(saved, now.plusSeconds(10)));

            return new FoodConfirmResult(saved, false,
                    "Logged \"" + saved.getMealName() + "\" (" + saved.getCalories() + " kcal) to " + normalizedCategory + ".");
        }
    }

    private String normalizeMealCategory(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        for (String valid : NutritionService.MEAL_CATEGORIES) {
            if (valid.equalsIgnoreCase(trimmed)) {
                return valid;
            }
        }
        return null;
    }

    private record RecentSubmission(NutritionLogDto log, Instant expiresAt) {}

    public record FoodConfirmResult(NutritionLogDto log, boolean duplicate, String message) {}

    public FoodScanResult scanFoodImage(MultipartFile imageFile) {
        if (imageFile == null || imageFile.isEmpty()) {
            return FoodScanResult.error(HttpStatus.BAD_REQUEST, "Please select a JPEG, PNG, or WebP food photo to scan.");
        }

        if (imageFile.getSize() > MAX_IMAGE_BYTES) {
            return FoodScanResult.error(HttpStatus.PAYLOAD_TOO_LARGE, "Image exceeds the maximum allowed size of 5 MB.");
        }

        String contentType = imageFile.getContentType();
        if (contentType != null && !contentType.isBlank()) {
            String normMime = contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
            if (!ALLOWED_MIME_TYPES.contains(normMime)) {
                return FoodScanResult.error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                        "Unsupported file type. Only JPEG, PNG, and WebP images are accepted.");
            }
        }

        byte[] bytes;
        try {
            bytes = imageFile.getBytes();
        } catch (IOException ex) {
            return FoodScanResult.error(HttpStatus.BAD_REQUEST, "Could not read the uploaded image.");
        }

        if (bytes.length == 0) {
            return FoodScanResult.error(HttpStatus.BAD_REQUEST, "Uploaded image is empty.");
        }
        if (bytes.length > MAX_IMAGE_BYTES) {
            return FoodScanResult.error(HttpStatus.PAYLOAD_TOO_LARGE, "Image exceeds the maximum allowed size of 5 MB.");
        }

        String detectedFormat = detectMagicFormat(bytes);
        if (detectedFormat == null) {
            return FoodScanResult.error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Invalid file signature. Only valid JPEG, PNG, and WebP images are accepted.");
        }

        if (!validateImageContent(bytes, detectedFormat)) {
            return FoodScanResult.error(HttpStatus.BAD_REQUEST,
                    "Invalid or corrupted image file, or image dimensions exceed 4096x4096.");
        }

        MlVisionResult visionResult = mlFoodVisionClient.predictFood(
                bytes, imageFile.getOriginalFilename(), contentType);

        if (!visionResult.available() || visionResult.response() == null) {
            FoodScanResponseDto fallback = new FoodScanResponseDto();
            fallback.setSuccess(false);
            fallback.setMlServiceAvailable(false);
            fallback.setLowConfidence(true);
            fallback.setCandidates(List.of());
            fallback.setMessage(visionResult.fallbackMessage() != null
                    ? visionResult.fallbackMessage()
                    : "Image recognition is temporarily unavailable. Manual food search and logging remain available.");
            fallback.setDisclaimer(DEFAULT_DISCLAIMER);
            return FoodScanResult.ok(fallback);
        }

        FastApiVisionResponse apiResp = visionResult.response();
        List<FoodScanCandidateDto> candidates = new ArrayList<>();
        boolean allLowConfidence = true;

        for (FastApiPrediction pred : apiResp.predictions().stream().limit(3).toList()) {
            double conf = pred.confidence();
            String band = classifyConfidence(conf);
            if (conf >= 0.40) {
                allLowConfidence = false;
            }
            candidates.add(mapPredictionToCandidate(pred, band));
        }

        FoodScanResponseDto dto = new FoodScanResponseDto();
        dto.setSuccess(true);
        dto.setMlServiceAvailable(true);
        dto.setCandidates(candidates);
        dto.setLowConfidence(allLowConfidence || candidates.isEmpty());
        dto.setModelName(apiResp.modelName());
        dto.setInferenceTimeMs(apiResp.inferenceTimeMs());
        dto.setDisclaimer(apiResp.disclaimer() != null && !apiResp.disclaimer().isBlank()
                ? apiResp.disclaimer()
                : DEFAULT_DISCLAIMER);

        if (dto.isLowConfidence()) {
            dto.setMessage("Low prediction confidence. Please verify the food item or search manually before logging.");
        }

        return FoodScanResult.ok(dto);
    }

    private FoodScanCandidateDto mapPredictionToCandidate(FastApiPrediction pred, String band) {
        FoodScanCandidateDto dto = new FoodScanCandidateDto();
        dto.setPredictedLabel(pred.label());
        dto.setConfidence(pred.confidence());
        dto.setConfidenceLevel(band);

        Optional<CatalogEntry> matchOpt = foodCatalogService.findBestMatch(pred.label());
        if (matchOpt.isPresent()) {
            CatalogEntry entry = matchOpt.get();
            ServingNutrition nutrition = foodCatalogService.calculateStandardServing(entry);
            dto.setMatched(true);
            dto.setFoodId(entry.id());
            dto.setName(entry.displayName());
            dto.setServingSize(nutrition.servingSizeLabel());
            dto.setServingWeightG(nutrition.servingWeightG());
            dto.setCalories(nutrition.calories());
            dto.setProteinG(nutrition.proteinG());
            dto.setCarbsG(nutrition.carbsG());
            dto.setFatsG(nutrition.fatsG());
            dto.setDataSource(entry.dataSource());
            dto.setIsEstimated(entry.isEstimated());
        } else {
            // Do not invent nutrition values for unmatched predictions
            dto.setMatched(false);
            dto.setFoodId(null);
            dto.setName(pred.displayLabel() != null && !pred.displayLabel().isBlank()
                    ? pred.displayLabel()
                    : FoodCatalogService.normalizeLabel(pred.label()));
        }
        return dto;
    }

    public static String classifyConfidence(double confidence) {
        if (confidence >= 0.70) {
            return "High";
        }
        if (confidence >= 0.40) {
            return "Medium";
        }
        return "Low";
    }

    public static String detectMagicFormat(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "JPEG";
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && (bytes[4] & 0xFF) == 0x0D && (bytes[5] & 0xFF) == 0x0A
                && (bytes[6] & 0xFF) == 0x1A && (bytes[7] & 0xFF) == 0x0A) {
            return "PNG";
        }
        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "WEBP";
        }
        return null;
    }

    private boolean validateImageContent(byte[] bytes, String detectedFormat) {
        if ("WEBP".equals(detectedFormat)) {
            return bytes.length >= 16
                    && bytes[12] == 'V' && bytes[13] == 'P' && bytes[14] == '8';
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                return false;
            }
            return image.getWidth() > 0
                    && image.getHeight() > 0
                    && image.getWidth() <= MAX_IMAGE_DIMENSION
                    && image.getHeight() <= MAX_IMAGE_DIMENSION;
        } catch (IOException | RuntimeException ex) {
            return false;
        }
    }

    public record FoodScanResult(HttpStatus status, FoodScanResponseDto body, String errorMessage) {
        public static FoodScanResult ok(FoodScanResponseDto body) {
            return new FoodScanResult(HttpStatus.OK, body, null);
        }

        public static FoodScanResult error(HttpStatus status, String message) {
            return new FoodScanResult(status, null, message);
        }

        public boolean isError() {
            return body == null;
        }
    }
}
