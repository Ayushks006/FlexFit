package com.flexfit.backend.service;

import com.flexfit.backend.dto.request.MlCoachInsightsRequest;
import com.flexfit.backend.dto.response.MlCoachInsightsResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.Objects;

/**
 * HTTP client for optional local FastAPI AI Fitness Coach enrichment.
 * Never sends PII or authentication credentials, and degrades gracefully on any failure.
 */
@Component
public class MlCoachClient {

    private static final Logger log = LoggerFactory.getLogger(MlCoachClient.class);
    private static final String COACH_INSIGHTS_PATH = "/api/v1/coach/insights";
    private static final int MAX_LOG_BODY_CHARS = 240;

    private final RestTemplate restTemplate;
    private final String mlServiceBaseUrl;

    @Autowired
    public MlCoachClient(
            @Value("${flexfit.ml-service.url:http://127.0.0.1:8000}") String mlServiceBaseUrl,
            @Value("${flexfit.ml-service.connect-timeout-ms:3000}") int connectTimeoutMs,
            @Value("${flexfit.ml-service.read-timeout-ms:8000}") int readTimeoutMs) {
        this(createRestTemplate(connectTimeoutMs, readTimeoutMs), mlServiceBaseUrl);
    }

    public MlCoachClient(RestTemplate restTemplate, String mlServiceBaseUrl) {
        this.restTemplate = restTemplate;
        this.mlServiceBaseUrl = mlServiceBaseUrl != null && mlServiceBaseUrl.endsWith("/")
                ? mlServiceBaseUrl.substring(0, mlServiceBaseUrl.length() - 1)
                : (mlServiceBaseUrl != null ? mlServiceBaseUrl : "http://127.0.0.1:8000");
    }

    private static RestTemplate createRestTemplate(int connectTimeoutMs, int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(500, connectTimeoutMs));
        factory.setReadTimeout(Math.max(1000, readTimeoutMs));
        return new RestTemplate(factory);
    }

    public MlCoachResult fetchCoachInsights(MlCoachInsightsRequest request) {
        if (request == null) {
            return MlCoachResult.unavailable("Coach metrics request was empty.");
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<MlCoachInsightsRequest> entity = new HttpEntity<>(request, headers);

        String targetUrl = mlServiceBaseUrl + COACH_INSIGHTS_PATH;
        try {
            ResponseEntity<MlCoachInsightsResponse> response = restTemplate.postForEntity(
                    targetUrl,
                    entity,
                    MlCoachInsightsResponse.class
            );

            MlCoachInsightsResponse payload = response.getBody();
            if (payload == null
                    || !payload.isSuccess()
                    || payload.getInsights() == null
                    || payload.getRecommendations() == null) {
                log.warn("ML coach endpoint {} returned invalid/unsuccessful payload (null={})",
                        targetUrl, payload == null);
                return MlCoachResult.unavailable("AI coach enrichment returned an invalid response.");
            }
            payload.setInsights(payload.getInsights().stream().filter(Objects::nonNull).toList());
            payload.setRecommendations(payload.getRecommendations().stream().filter(Objects::nonNull).toList());
            return MlCoachResult.ok(payload);
        } catch (HttpStatusCodeException ex) {
            String safeBody = truncateForLog(ex.getResponseBodyAsString());
            log.warn("ML coach endpoint {} returned HTTP {} (body={})",
                    targetUrl, ex.getStatusCode().value(), safeBody);
            return MlCoachResult.unavailable("AI coach enrichment service returned an error.");
        } catch (ResourceAccessException ex) {
            Throwable rootCause = ex.getMostSpecificCause();
            String rootType = rootCause != null ? rootCause.getClass().getSimpleName() : ex.getClass().getSimpleName();
            log.warn("ML coach request to {} failed ({}): {}",
                    targetUrl, rootType, rootCause != null ? rootCause.getMessage() : ex.getMessage());
            if (ex.getCause() instanceof SocketTimeoutException || rootCause instanceof SocketTimeoutException) {
                return MlCoachResult.unavailable("AI coach enrichment timed out; showing deterministic Java guidance.");
            }
            return MlCoachResult.unavailable("AI coach enrichment service is offline; showing deterministic Java guidance.");
        } catch (RestClientException | IllegalArgumentException ex) {
            log.warn("ML coach request to {} failed ({}): {}",
                    targetUrl, ex.getClass().getSimpleName(), ex.getMessage());
            return MlCoachResult.unavailable("AI coach enrichment returned an unreadable response.");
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

    public record MlCoachResult(boolean available, MlCoachInsightsResponse response, String message) {
        public static MlCoachResult ok(MlCoachInsightsResponse response) {
            return new MlCoachResult(true, response, null);
        }

        public static MlCoachResult unavailable(String message) {
            return new MlCoachResult(false, null, message);
        }
    }
}
