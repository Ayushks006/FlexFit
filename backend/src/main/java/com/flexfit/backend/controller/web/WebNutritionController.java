package com.flexfit.backend.controller.web;

import com.flexfit.backend.dto.request.FoodScanConfirmRequest;
import com.flexfit.backend.dto.request.MealCompletionRequest;
import com.flexfit.backend.dto.request.NutritionLogRequest;
import com.flexfit.backend.dto.response.ApiResponse;
import com.flexfit.backend.dto.response.FitnessProfileDto;
import com.flexfit.backend.dto.response.FoodRecommendationDto;
import com.flexfit.backend.dto.response.FoodScanCandidateDto;
import com.flexfit.backend.dto.response.FoodScanResponseDto;
import com.flexfit.backend.dto.response.NutritionSummaryDto;
import com.flexfit.backend.dto.response.TaskCompletionResultDto;
import com.flexfit.backend.dto.response.TodayTasksSummaryDto;
import com.flexfit.backend.dto.response.UserDto;
import com.flexfit.backend.exception.InvalidRequestException;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.service.AuthService;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.FoodCatalogService;
import com.flexfit.backend.service.FoodScanService;
import com.flexfit.backend.service.FoodScanService.FoodConfirmResult;
import com.flexfit.backend.service.FoodScanService.FoodScanResult;
import com.flexfit.backend.service.NutritionService;
import com.flexfit.backend.service.ProfileService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.sql.SQLTransientConnectionException;
import java.time.LocalDate;
import java.util.List;

@Controller
public class WebNutritionController {

    private final AuthService authService;
    private final ProfileService profileService;
    private final NutritionService nutritionService;
    private final DailyTaskService dailyTaskService;
    private final FoodScanService foodScanService;
    private final FoodCatalogService foodCatalogService;

    public WebNutritionController(AuthService authService,
                                  ProfileService profileService,
                                  NutritionService nutritionService,
                                  DailyTaskService dailyTaskService) {
        this(authService, profileService, nutritionService, dailyTaskService, null, null);
    }

    @Autowired
    public WebNutritionController(AuthService authService,
                                  ProfileService profileService,
                                  NutritionService nutritionService,
                                  DailyTaskService dailyTaskService,
                                  FoodScanService foodScanService,
                                  FoodCatalogService foodCatalogService) {
        this.authService = authService;
        this.profileService = profileService;
        this.nutritionService = nutritionService;
        this.dailyTaskService = dailyTaskService;
        this.foodScanService = foodScanService;
        this.foodCatalogService = foodCatalogService;
    }

    @GetMapping("/nutrition")
    public String nutritionPage(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(name = "historyDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate historyDate,
            Model model) {
        LocalDate selectedDate = date != null ? date : LocalDate.now();
        populateNutritionModel(userDetails.getUsername(), selectedDate, historyDate, model);

        if (!model.containsAttribute("nutritionLogRequest")) {
            NutritionLogRequest defaultReq = new NutritionLogRequest();
            defaultReq.setLoggedDate(selectedDate);
            defaultReq.setProteinG(BigDecimal.ZERO);
            defaultReq.setCarbsG(BigDecimal.ZERO);
            defaultReq.setFatsG(BigDecimal.ZERO);
            model.addAttribute("nutritionLogRequest", defaultReq);
        }
        return "web/nutrition";
    }

    @PostMapping("/nutrition/complete-recommended")
    public String completeRecommendedMeal(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @ModelAttribute MealCompletionRequest request,
            BindingResult bindingResult,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            RedirectAttributes redirectAttributes) {

        LocalDate targetDate = date != null ? date : LocalDate.now();

        if (bindingResult.hasErrors()) {
            String msg = bindingResult.getFieldErrors().isEmpty()
                    ? "Invalid meal completion values."
                    : bindingResult.getFieldErrors().get(0).getDefaultMessage();
            redirectAttributes.addFlashAttribute("errorMessage", msg);
            return "redirect:/nutrition?date=" + targetDate;
        }

        if (request.getConfirmed() == null || !request.getConfirmed()) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Confirmation required: please check the box to confirm that you consumed this meal.");
            return "redirect:/nutrition?date=" + targetDate;
        }

        TaskCompletionResultDto result = dailyTaskService.completeRecommendedMeal(
                userDetails.getUsername(), request);

        if (result.isDuplicate()) {
            redirectAttributes.addFlashAttribute("infoMessage", result.getMessage());
        } else {
            redirectAttributes.addFlashAttribute("successMessage", result.getMessage());
            redirectAttributes.addFlashAttribute("pointsAwarded", result.getPointsAwarded());
        }

        return "redirect:/nutrition?date=" + targetDate;
    }

    @GetMapping("/nutrition/alternatives")
    @ResponseBody
    public ResponseEntity<ApiResponse<List<FoodRecommendationDto>>> getMealAlternatives(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "mealType") String mealType,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        List<FoodRecommendationDto> alternatives = dailyTaskService.getMealAlternatives(
                userDetails.getUsername(), mealType, date);
        return ResponseEntity.ok(ApiResponse.success("Meal alternatives loaded", alternatives));
    }

    @PostMapping("/nutrition/replace-recommended")
    public String replaceRecommendedMeal(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "mealType") String mealType,
            @RequestParam(name = "mealName") String mealName,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            RedirectAttributes redirectAttributes) {
        LocalDate targetDate = date != null ? date : LocalDate.now();
        try {
            FoodRecommendationDto replaced = dailyTaskService.replaceRecommendedMeal(
                    userDetails.getUsername(), mealType, mealName, targetDate);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Replaced " + mealType + " recommendation with \"" + replaced.getName() + "\". Confirm consumption when ready to earn points.");
        } catch (InvalidRequestException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/nutrition?date=" + targetDate;
    }

    @PostMapping("/nutrition/scan")
    @ResponseBody
    public ResponseEntity<ApiResponse<FoodScanResponseDto>> scanFood(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "image", required = false) MultipartFile image) {
        if (foodScanService == null) {
            return ResponseEntity.status(503)
                    .body(ApiResponse.error("Food scanning service is unavailable."));
        }
        FoodScanResult result = foodScanService.scanFoodImage(image);
        if (result.isError()) {
            return ResponseEntity.status(result.status())
                    .body(ApiResponse.error(result.errorMessage()));
        }
        FoodScanResponseDto body = result.body();
        String msg = body.isSuccess()
                ? (body.isLowConfidence() ? body.getMessage() : "Food scan candidates ready for review")
                : body.getMessage();
        return ResponseEntity.ok(ApiResponse.success(msg, body));
    }

    @GetMapping("/nutrition/foods/search")
    @ResponseBody
    public ResponseEntity<ApiResponse<List<FoodScanCandidateDto>>> searchFoodCatalog(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "q", defaultValue = "") String query) {
        if (foodCatalogService == null) {
            return ResponseEntity.ok(ApiResponse.success("Catalog unavailable", List.of()));
        }
        List<FoodScanCandidateDto> results = foodCatalogService.search(query, 8).stream()
                .map(entry -> {
                    FoodCatalogService.ServingNutrition n = foodCatalogService.calculateStandardServing(entry);
                    FoodScanCandidateDto dto = new FoodScanCandidateDto();
                    dto.setFoodId(entry.id());
                    dto.setName(entry.displayName());
                    dto.setPredictedLabel(entry.id());
                    dto.setMatched(true);
                    dto.setServingSize(n.servingSizeLabel());
                    dto.setServingWeightG(n.servingWeightG());
                    dto.setCalories(n.calories());
                    dto.setProteinG(n.proteinG());
                    dto.setCarbsG(n.carbsG());
                    dto.setFatsG(n.fatsG());
                    dto.setDataSource(entry.dataSource());
                    dto.setIsEstimated(entry.isEstimated());
                    return dto;
                })
                .toList();
        return ResponseEntity.ok(ApiResponse.success("Food catalog search results", results));
    }

    @PostMapping("/nutrition/scan/confirm")
    @ResponseBody
    public ResponseEntity<ApiResponse<FoodConfirmResult>> confirmScannedMeal(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody FoodScanConfirmRequest request,
            BindingResult bindingResult) {
        if (foodScanService == null) {
            return ResponseEntity.status(503)
                    .body(ApiResponse.error("Food logging service is unavailable."));
        }
        if (bindingResult.hasErrors()) {
            String errMsg = bindingResult.getAllErrors().get(0).getDefaultMessage();
            return ResponseEntity.badRequest().body(ApiResponse.error(errMsg));
        }
        try {
            FoodConfirmResult result = foodScanService.confirmAndLogMeal(userDetails.getUsername(), request);
            return ResponseEntity.ok(ApiResponse.success(result.message(), result));
        } catch (InvalidRequestException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    @PostMapping("/nutrition/log")
    public String logMeal(@AuthenticationPrincipal UserDetails userDetails,
                          @Valid @ModelAttribute("nutritionLogRequest") NutritionLogRequest nutritionLogRequest,
                          BindingResult bindingResult,
                          RedirectAttributes redirectAttributes,
                          Model model) {
        LocalDate selectedDate = nutritionLogRequest.getLoggedDate() != null
                ? nutritionLogRequest.getLoggedDate()
                : LocalDate.now();

        if (bindingResult.hasErrors()) {
            populateNutritionModel(userDetails.getUsername(), selectedDate, null, model);
            return "web/nutrition";
        }

        nutritionService.logMeal(userDetails.getUsername(), nutritionLogRequest);
        redirectAttributes.addFlashAttribute("successMessage", "Meal logged to your nutrition tracker.");
        return "redirect:/nutrition?date=" + selectedDate;
    }

    @PostMapping("/nutrition/{id}/delete")
    public String deleteMeal(@AuthenticationPrincipal UserDetails userDetails,
                             @PathVariable("id") Long id,
                             @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                             RedirectAttributes redirectAttributes) {
        nutritionService.deleteMeal(userDetails.getUsername(), id);
        redirectAttributes.addFlashAttribute("successMessage", "Meal entry removed and daily totals updated.");
        LocalDate targetDate = date != null ? date : LocalDate.now();
        return "redirect:/nutrition?date=" + targetDate;
    }

    private void populateNutritionModel(String username,
                                        LocalDate selectedDate,
                                        LocalDate historyDate,
                                        Model model) {
        ProfileService.UserProfileContext ctx = profileService.getUserProfileContext(username);
        NutritionSummaryDto nutritionSummary = nutritionService.getDailySummary(
                ctx.user(), ctx.profile(), selectedDate, null);
        TodayTasksSummaryDto todayTasks = dailyTaskService.getTodayTasksSummary(ctx.user(), ctx.profile());

        model.addAttribute("currentUser", ctx.userDto());
        model.addAttribute("profile", ctx.profileDto());
        model.addAttribute("activePage", "nutrition");
        model.addAttribute("pageTitle", "Diet & Nutrition");
        model.addAttribute("selectedDate", selectedDate);
        model.addAttribute("historyDate", historyDate);
        model.addAttribute("mealCategories", NutritionService.MEAL_CATEGORIES);
        model.addAttribute("nutritionSummary", nutritionSummary);
        model.addAttribute("nutritionHistory", nutritionService.getNutritionHistory(ctx.user(), historyDate));
        model.addAttribute("foodRecommendations", nutritionService.getFoodRecommendations(ctx.profile(), nutritionSummary));
        model.addAttribute("todayTasks", todayTasks);
    }

    @ExceptionHandler({
            MaxUploadSizeExceededException.class,
            MultipartException.class,
            MissingServletRequestPartException.class,
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            CannotGetJdbcConnectionException.class,
            SQLTransientConnectionException.class
    })
    public Object handleNutritionJsonErrors(Exception ex, HttpServletRequest request) throws Exception {
        String uri = request != null ? request.getRequestURI() : "";
        boolean isJsonEndpoint = uri.startsWith("/nutrition/scan")
                || uri.startsWith("/nutrition/alternatives")
                || uri.startsWith("/nutrition/foods/search");
        if (!isJsonEndpoint) {
            throw ex;
        }
        if (ex instanceof MaxUploadSizeExceededException) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                    .body(ApiResponse.error("Uploaded image exceeds the maximum allowed size of 5 MB."));
        }
        if (ex instanceof CannotGetJdbcConnectionException || ex instanceof SQLTransientConnectionException) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.error("Database service is temporarily unavailable. Please try again later."));
        }
        if (ex instanceof HttpMessageNotReadableException) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Malformed or unreadable JSON request payload."));
        }
        if (ex instanceof MultipartException || ex instanceof MissingServletRequestPartException) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Invalid multipart image upload request."));
        }
        return ResponseEntity.badRequest()
                .body(ApiResponse.error("Invalid request parameter."));
    }
}
