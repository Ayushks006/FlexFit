package com.flexfit.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flexfit.backend.dto.request.FoodScanConfirmRequest;
import com.flexfit.backend.dto.request.NutritionLogRequest;
import com.flexfit.backend.dto.response.FoodScanCandidateDto;
import com.flexfit.backend.dto.response.FoodScanResponseDto;
import com.flexfit.backend.dto.response.NutritionLogDto;
import com.flexfit.backend.exception.InvalidRequestException;
import com.flexfit.backend.service.FoodCatalogService;
import com.flexfit.backend.service.FoodScanService;
import com.flexfit.backend.service.FoodScanService.FoodConfirmResult;
import com.flexfit.backend.service.FoodScanService.FoodScanResult;
import com.flexfit.backend.service.MlFoodVisionClient;
import com.flexfit.backend.service.NutritionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class FoodScanServiceTest {

    private FoodCatalogService catalogService;
    private RestTemplate restTemplate;
    private MockRestServiceServer mockServer;
    private NutritionService nutritionService;
    private FoodScanService foodScanService;

    @BeforeEach
    void setUp() {
        catalogService = new FoodCatalogService(new ObjectMapper());
        restTemplate = new RestTemplate();
        mockServer = MockRestServiceServer.createServer(restTemplate);
        nutritionService = Mockito.mock(NutritionService.class);
        MlFoodVisionClient client = new MlFoodVisionClient(restTemplate, "http://localhost:8000");
        foodScanService = new FoodScanService(client, catalogService, nutritionService);
    }

    private byte[] createValidJpegBytes() throws IOException {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", baos);
        return baos.toByteArray();
    }

    @Test
    @DisplayName("Catalog exact and alias matching resolves Indian foods and rejects unrelated labels")
    void testCatalogExactAliasAndUnmatched() {
        assertTrue(catalogService.size() >= 26);

        var exact = catalogService.findBestMatch("chicken_curry");
        assertTrue(exact.isPresent());
        assertEquals("Chicken Curry", exact.get().displayName());

        var alias1 = catalogService.findBestMatch("phulka");
        assertTrue(alias1.isPresent());
        assertEquals("roti_chapati", alias1.get().id());

        var alias2 = catalogService.findBestMatch("dahi");
        assertTrue(alias2.isPresent());
        assertEquals("curd", alias2.get().id());

        var unmatched = catalogService.findBestMatch("french_fries");
        assertTrue(unmatched.isEmpty());
    }

    @Test
    @DisplayName("Valid scan sends multipart/form-data, parses FastAPI response, and maps matched & unmatched candidates")
    void testValidScanMultipartAndMapping() throws Exception {
        String fastApiJson = """
                {
                  "success": true,
                  "predictions": [
                    {"label": "chicken_curry", "display_label": "Chicken Curry", "confidence": 0.78, "confidence_level": "High"},
                    {"label": "samosa", "display_label": "Samosa", "confidence": 0.15, "confidence_level": "Low"},
                    {"label": "french_fries", "display_label": "French Fries", "confidence": 0.05, "confidence_level": "Low"}
                  ],
                  "model_name": "onnx-community/swin-finetuned-food101-ONNX (INT8)",
                  "inference_time_ms": 142.5,
                  "disclaimer": "Estimate only"
                }
                """;

        mockServer.expect(requestTo("http://localhost:8000/api/v1/vision/predict-food"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Content-Type", containsString("multipart/form-data")))
                .andExpect(content().string(containsString("name=\"image\"")))
                .andRespond(withSuccess(fastApiJson, MediaType.APPLICATION_JSON));

        MockMultipartFile file = new MockMultipartFile(
                "image", "curry.jpg", "image/jpeg", createValidJpegBytes());

        FoodScanResult result = foodScanService.scanFoodImage(file);
        mockServer.verify();

        assertFalse(result.isError());
        FoodScanResponseDto body = result.body();
        assertTrue(body.isSuccess());
        assertTrue(body.isMlServiceAvailable());
        assertFalse(body.isLowConfidence());
        assertEquals(3, body.getCandidates().size());

        FoodScanCandidateDto first = body.getCandidates().get(0);
        assertTrue(first.isMatched());
        assertEquals("chicken_curry", first.getFoodId());
        assertEquals("High", first.getConfidenceLevel());
        assertNotNull(first.getCalories());
        assertNotNull(first.getProteinG());

        FoodScanCandidateDto unmatched = body.getCandidates().get(2);
        assertFalse(unmatched.isMatched());
        assertNull(unmatched.getFoodId());
        assertNull(unmatched.getCalories());
    }

    @Test
    @DisplayName("All low-confidence predictions set lowConfidence=true with verification message")
    void testLowConfidenceHandling() throws Exception {
        String fastApiJson = """
                {
                  "success": true,
                  "predictions": [
                    {"label": "lasagna", "display_label": "Lasagna", "confidence": 0.12, "confidence_level": "Low"},
                    {"label": "baklava", "display_label": "Baklava", "confidence": 0.09, "confidence_level": "Low"}
                  ],
                  "model_name": "onnx-community/swin-finetuned-food101-ONNX (INT8)",
                  "inference_time_ms": 150.0,
                  "disclaimer": "Estimate only"
                }
                """;

        mockServer.expect(requestTo("http://localhost:8000/api/v1/vision/predict-food"))
                .andRespond(withSuccess(fastApiJson, MediaType.APPLICATION_JSON));

        MockMultipartFile file = new MockMultipartFile(
                "image", "unknown.jpg", "image/jpeg", createValidJpegBytes());
        FoodScanResult result = foodScanService.scanFoodImage(file);

        assertFalse(result.isError());
        assertTrue(result.body().isLowConfidence());
        assertNotNull(result.body().getMessage());
        assertTrue(result.body().getMessage().toLowerCase().contains("low"));
    }

    @Test
    @DisplayName("FastAPI unavailable, timeout, and invalid responses return controlled fallback without crashing")
    void testFastApiFallbackScenarios() throws Exception {
        byte[] jpg = createValidJpegBytes();
        MockMultipartFile file = new MockMultipartFile("image", "meal.jpg", "image/jpeg", jpg);

        // 1. 503 Unavailable
        mockServer.expect(requestTo("http://localhost:8000/api/v1/vision/predict-food"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        FoodScanResult r503 = foodScanService.scanFoodImage(file);
        assertFalse(r503.isError());
        assertFalse(r503.body().isSuccess());
        assertFalse(r503.body().isMlServiceAvailable());
        assertTrue(r503.body().getCandidates().isEmpty());

        // 2. Timeout
        mockServer.reset();
        mockServer.expect(requestTo("http://localhost:8000/api/v1/vision/predict-food"))
                .andRespond(req -> {
                    throw new ResourceAccessException("Read timed out", new SocketTimeoutException("timeout"));
                });
        FoodScanResult rTimeout = foodScanService.scanFoodImage(file);
        assertFalse(rTimeout.isError());
        assertFalse(rTimeout.body().isMlServiceAvailable());
        assertTrue(rTimeout.body().getMessage().toLowerCase().contains("timed out"));

        // 3. Invalid JSON response
        mockServer.reset();
        mockServer.expect(requestTo("http://localhost:8000/api/v1/vision/predict-food"))
                .andRespond(withSuccess("{not-valid-json", MediaType.APPLICATION_JSON));
        FoodScanResult rInvalid = foodScanService.scanFoodImage(file);
        assertFalse(rInvalid.isError());
        assertFalse(rInvalid.body().isMlServiceAvailable());
        assertTrue(rInvalid.body().getMessage().toLowerCase().contains("unreadable"));

        // 4. Connection refused
        mockServer.reset();
        mockServer.expect(requestTo("http://localhost:8000/api/v1/vision/predict-food"))
                .andRespond(req -> {
                    throw new ResourceAccessException("I/O error on POST", new ConnectException("Connection refused: connect"));
                });
        FoodScanResult rConnRefused = foodScanService.scanFoodImage(file);
        assertFalse(rConnRefused.isError());
        assertFalse(rConnRefused.body().isSuccess());
        assertFalse(rConnRefused.body().isMlServiceAvailable());
        assertTrue(rConnRefused.body().getCandidates().isEmpty());
        assertTrue(rConnRefused.body().getMessage().toLowerCase().contains("offline"));
        assertFalse(rConnRefused.body().getMessage().contains("ConnectException"));

        // 5. HTTP 500 error with internal body (must not leak to browser)
        mockServer.reset();
        mockServer.expect(requestTo("http://localhost:8000/api/v1/vision/predict-food"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"INFERENCE_FAILED\",\"message\":\"Traceback internal secret path\"}"));
        FoodScanResult r500 = foodScanService.scanFoodImage(file);
        assertFalse(r500.isError());
        assertFalse(r500.body().isMlServiceAvailable());
        assertTrue(r500.body().getMessage().toLowerCase().contains("could not process"));
        assertFalse(r500.body().getMessage().contains("Traceback"));

        // 6. Malformed/unsuccessful JSON payload (success=false, predictions=null)
        mockServer.reset();
        mockServer.expect(requestTo("http://localhost:8000/api/v1/vision/predict-food"))
                .andRespond(withSuccess("{\"success\":false,\"predictions\":null}", MediaType.APPLICATION_JSON));
        FoodScanResult rMalformedPayload = foodScanService.scanFoodImage(file);
        assertFalse(rMalformedPayload.isError());
        assertFalse(rMalformedPayload.body().isMlServiceAvailable());
        assertTrue(rMalformedPayload.body().getMessage().toLowerCase().contains("invalid response"));
    }

    @Test
    @DisplayName("Invalid, spoofed, and oversized images are rejected before calling FastAPI")
    void testInvalidAndOversizedImageRejection() {
        MockMultipartFile svg = new MockMultipartFile(
                "image", "evil.svg", "image/svg+xml", "<svg></svg>".getBytes());
        FoodScanResult rSvg = foodScanService.scanFoodImage(svg);
        assertTrue(rSvg.isError());
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, rSvg.status());

        MockMultipartFile corrupt = new MockMultipartFile(
                "image", "bad.jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00, 0x11});
        FoodScanResult rCorrupt = foodScanService.scanFoodImage(corrupt);
        assertTrue(rCorrupt.isError());
        assertEquals(HttpStatus.BAD_REQUEST, rCorrupt.status());

        byte[] oversizedBytes = new byte[(int) FoodScanService.MAX_IMAGE_BYTES + 10];
        oversizedBytes[0] = (byte) 0xFF;
        oversizedBytes[1] = (byte) 0xD8;
        oversizedBytes[2] = (byte) 0xFF;
        MockMultipartFile oversized = new MockMultipartFile(
                "image", "huge.jpg", "image/jpeg", oversizedBytes);
        FoodScanResult rBig = foodScanService.scanFoodImage(oversized);
        assertTrue(rBig.isError());
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, rBig.status());
    }

    @Test
    @DisplayName("confirmAndLogMeal recalculates nutrition on server, delegates to NutritionService, and prevents duplicates")
    void testConfirmAndLogMealRecalculationAndDedup() {
        when(nutritionService.logMeal(eq("athlete1"), any(NutritionLogRequest.class))).thenAnswer(inv -> {
            NutritionLogRequest r = inv.getArgument(1);
            return new NutritionLogDto(101L, r.getMealName(), r.getMealType(),
                    r.getCalories(), r.getProteinG(), r.getCarbsG(), r.getFatsG(),
                    r.getLoggedDate(), LocalDateTime.now());
        });

        FoodScanConfirmRequest req = new FoodScanConfirmRequest();
        req.setFoodId("roti_chapati");
        req.setMealType("lunch");
        req.setServingMultiplier(new BigDecimal("2"));
        req.setLoggedDate(LocalDate.now());
        req.setSubmissionId("sub-uuid-1");

        FoodConfirmResult first = foodScanService.confirmAndLogMeal("athlete1", req);
        assertFalse(first.duplicate());
        assertEquals(101L, first.log().getId());
        assertEquals("Lunch", first.log().getMealType());
        assertEquals("Roti / Chapati (2x)", first.log().getMealName());
        assertEquals(172, first.log().getCalories());
        assertEquals(new BigDecimal("5.60"), first.log().getProteinG());

        ArgumentCaptor<NutritionLogRequest> captor = ArgumentCaptor.forClass(NutritionLogRequest.class);
        verify(nutritionService, times(1)).logMeal(eq("athlete1"), captor.capture());
        assertEquals(172, captor.getValue().getCalories());

        // Duplicate submission with same submissionId does not call logMeal again
        FoodConfirmResult second = foodScanService.confirmAndLogMeal("athlete1", req);
        assertTrue(second.duplicate());
        assertEquals(101L, second.log().getId());
        verify(nutritionService, times(1)).logMeal(eq("athlete1"), any());
    }

    @Test
    @DisplayName("confirmAndLogMeal rejects unknown foodId, invalid category, and out-of-range serving multiplier")
    void testConfirmAndLogMealValidationErrors() {
        FoodScanConfirmRequest badFood = new FoodScanConfirmRequest();
        badFood.setFoodId("unknown_food_999");
        badFood.setMealType("Breakfast");
        badFood.setServingMultiplier(BigDecimal.ONE);
        assertThrows(InvalidRequestException.class, () -> foodScanService.confirmAndLogMeal("athlete1", badFood));

        FoodScanConfirmRequest badCategory = new FoodScanConfirmRequest();
        badCategory.setFoodId("roti_chapati");
        badCategory.setMealType("MidnightSnack");
        badCategory.setServingMultiplier(BigDecimal.ONE);
        assertThrows(InvalidRequestException.class, () -> foodScanService.confirmAndLogMeal("athlete1", badCategory));

        FoodScanConfirmRequest badMult = new FoodScanConfirmRequest();
        badMult.setFoodId("roti_chapati");
        badMult.setMealType("Breakfast");
        badMult.setServingMultiplier(new BigDecimal("0.1"));
        assertThrows(InvalidRequestException.class, () -> foodScanService.confirmAndLogMeal("athlete1", badMult));

        verifyNoInteractions(nutritionService);
    }
}
