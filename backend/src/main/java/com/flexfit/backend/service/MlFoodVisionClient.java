package com.flexfit.backend.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Objects;

@Component
public class MlFoodVisionClient {

    private static final Logger log = LoggerFactory.getLogger(MlFoodVisionClient.class);
    private static final String PREDICT_FOOD_PATH = "/api/v1/vision/predict-food";
    private static final int MAX_LOG_BODY_CHARS = 240;

    private final RestTemplate restTemplate;
    private final String mlServiceBaseUrl;

    @Autowired
    public MlFoodVisionClient(
            @Value("${flexfit.ml-service.url:http://localhost:8000}") String mlServiceBaseUrl,
            @Value("${flexfit.ml-service.connect-timeout-ms:3000}") int connectTimeoutMs,
            @Value("${flexfit.ml-service.read-timeout-ms:8000}") int readTimeoutMs) {
        this(createRestTemplate(connectTimeoutMs, readTimeoutMs), mlServiceBaseUrl);
    }

    public MlFoodVisionClient(RestTemplate restTemplate, String mlServiceBaseUrl) {
        this.restTemplate = restTemplate;
        this.mlServiceBaseUrl = mlServiceBaseUrl != null && mlServiceBaseUrl.endsWith("/")
                ? mlServiceBaseUrl.substring(0, mlServiceBaseUrl.length() - 1)
                : (mlServiceBaseUrl != null ? mlServiceBaseUrl : "http://localhost:8000");
    }

    private static RestTemplate createRestTemplate(int connectTimeoutMs, int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(500, connectTimeoutMs));
        factory.setReadTimeout(Math.max(1000, readTimeoutMs));
        return new RestTemplate(factory);
    }

    public MlVisionResult predictFood(byte[] imageBytes, String filename, String contentType) {
        if (imageBytes == null || imageBytes.length == 0) {
            return MlVisionResult.unavailable("No image data provided. Manual food search remains available.");
        }
        String safeFilename = (filename != null && !filename.isBlank()) ? filename : "food.jpg";
        MediaType partMediaType = parseMediaType(contentType);

        ByteArrayResource resource = new ByteArrayResource(imageBytes) {
            @Override
            public String getFilename() {
                return safeFilename;
            }
        };

        HttpHeaders partHeaders = new HttpHeaders();
        partHeaders.setContentType(partMediaType);
        HttpEntity<ByteArrayResource> filePart = new HttpEntity<>(resource, partHeaders);

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("image", filePart);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(body, headers);

        String targetUrl = mlServiceBaseUrl + PREDICT_FOOD_PATH;
        try {
            ResponseEntity<FastApiVisionResponse> response = restTemplate.postForEntity(
                    targetUrl,
                    requestEntity,
                    FastApiVisionResponse.class
            );

            FastApiVisionResponse payload = response.getBody();
            List<FastApiPrediction> cleanPredictions = payload != null && payload.predictions() != null
                    ? payload.predictions().stream()
                            .filter(Objects::nonNull)
                            .filter(p -> p.label() != null && !p.label().isBlank())
                            .toList()
                    : List.of();
            if (payload == null || !payload.success() || payload.predictions() == null || cleanPredictions.isEmpty()) {
                log.warn("ML vision endpoint {} returned invalid/unsuccessful payload (null={})",
                        targetUrl, payload == null);
                return MlVisionResult.unavailable("Food recognition returned an invalid response. Manual food search remains available.");
            }
            FastApiVisionResponse sanitized = new FastApiVisionResponse(
                    payload.success(),
                    cleanPredictions,
                    payload.modelName(),
                    payload.inferenceTimeMs(),
                    payload.disclaimer()
            );
            return MlVisionResult.ok(sanitized);
        } catch (HttpStatusCodeException ex) {
            String safeBody = truncateForLog(ex.getResponseBodyAsString());
            log.warn("ML vision endpoint {} returned HTTP {} (body={})",
                    targetUrl, ex.getStatusCode().value(), safeBody);
            if (ex.getStatusCode().value() == 503) {
                return MlVisionResult.unavailable("Food recognition model is currently unavailable. Manual food search and logging remain available.");
            }
            return MlVisionResult.unavailable("Food recognition service could not process this image right now. Please search or log manually.");
        } catch (ResourceAccessException ex) {
            Throwable rootCause = ex.getMostSpecificCause();
            String rootType = rootCause != null ? rootCause.getClass().getSimpleName() : ex.getClass().getSimpleName();
            log.warn("ML vision request to {} failed ({}): {}",
                    targetUrl, rootType, rootCause != null ? rootCause.getMessage() : ex.getMessage());
            if (ex.getCause() instanceof SocketTimeoutException || rootCause instanceof SocketTimeoutException) {
                return MlVisionResult.unavailable("Food recognition timed out. Please try again or use manual food search.");
            }
            return MlVisionResult.unavailable("Food recognition service is offline or unreachable. Manual food search and logging remain available.");
        } catch (RestClientException | IllegalArgumentException ex) {
            log.warn("ML vision request to {} failed ({}): {}",
                    targetUrl, ex.getClass().getSimpleName(), ex.getMessage());
            return MlVisionResult.unavailable("Food recognition returned an unreadable response. Manual food search remains available.");
        }
    }

    private static String truncateForLog(String body) {
        if (body == null || body.isBlank()) {
            return "<empty>";
        }
        String singleLine = body.replaceAll("[\\r\\n\\t]+", " ").trim();
        if (singleLine.length() <= MAX_LOG_BODY_CHARS) {
            return singleLine;
        }
        return singleLine.substring(0, MAX_LOG_BODY_CHARS) + "...(truncated)";
    }

    private MediaType parseMediaType(String contentType) {
        if (contentType != null && !contentType.isBlank()) {
            try {
                return MediaType.parseMediaType(contentType);
            } catch (IllegalArgumentException ignored) {
                // Fall back to octet-stream
            }
        }
        return MediaType.IMAGE_JPEG;
    }

    public record MlVisionResult(boolean available, FastApiVisionResponse response, String fallbackMessage) {
        public static MlVisionResult ok(FastApiVisionResponse response) {
            return new MlVisionResult(true, response, null);
        }

        public static MlVisionResult unavailable(String message) {
            return new MlVisionResult(false, null, message);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FastApiVisionResponse(
            @JsonProperty("success") boolean success,
            @JsonProperty("predictions") List<FastApiPrediction> predictions,
            @JsonProperty("model_name") String modelName,
            @JsonProperty("inference_time_ms") Double inferenceTimeMs,
            @JsonProperty("disclaimer") String disclaimer
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FastApiPrediction(
            @JsonProperty("label") String label,
            @JsonProperty("display_label") String displayLabel,
            @JsonProperty("confidence") double confidence,
            @JsonProperty("confidence_level") String confidenceLevel
    ) {}
}
