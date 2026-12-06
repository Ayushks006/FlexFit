package com.flexfit.backend.controller.web;

import com.flexfit.backend.dto.request.WorkoutLogRequest;
import com.flexfit.backend.dto.response.ApiResponse;
import com.flexfit.backend.dto.response.FitnessProfileDto;
import com.flexfit.backend.dto.response.RecommendedWorkoutDto;
import com.flexfit.backend.dto.response.TaskCompletionResultDto;
import com.flexfit.backend.dto.response.UserDto;
import com.flexfit.backend.exception.InvalidRequestException;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.service.AuthService;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.ProfileService;
import com.flexfit.backend.service.WorkoutAndChallengeGeneratorService;
import com.flexfit.backend.service.WorkoutService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
public class WebWorkoutController {

    private static final List<String> WORKOUT_CATEGORIES = List.of(
            "Strength", "Cardio", "HIIT & Conditioning", "Full Body", "Mobility", "Core"
    );

    private final AuthService authService;
    private final ProfileService profileService;
    private final WorkoutService workoutService;
    private final DailyTaskService dailyTaskService;
    private final WorkoutAndChallengeGeneratorService generatorService;

    public WebWorkoutController(AuthService authService,
                                ProfileService profileService,
                                WorkoutService workoutService,
                                DailyTaskService dailyTaskService) {
        this(authService, profileService, workoutService, dailyTaskService, null);
    }

    @Autowired
    public WebWorkoutController(AuthService authService,
                                ProfileService profileService,
                                WorkoutService workoutService,
                                DailyTaskService dailyTaskService,
                                WorkoutAndChallengeGeneratorService generatorService) {
        this.authService = authService;
        this.profileService = profileService;
        this.workoutService = workoutService;
        this.dailyTaskService = dailyTaskService;
        this.generatorService = generatorService;
    }

    @GetMapping("/workouts")
    public String workoutsPage(@AuthenticationPrincipal UserDetails userDetails, Model model) {
        populateWorkoutModel(userDetails.getUsername(), model);
        if (!model.containsAttribute("workoutLogRequest")) {
            WorkoutLogRequest defaultReq = new WorkoutLogRequest();
            defaultReq.setDurationMin(30);
            model.addAttribute("workoutLogRequest", defaultReq);
        }
        return "web/workouts";
    }

    @GetMapping("/workouts/active")
    public String activeWorkoutPage(@AuthenticationPrincipal UserDetails userDetails,
                                    @RequestParam(name = "plan", defaultValue = "0") int planIndex,
                                    @RequestParam(name = "generated", required = false) Integer generatedIndex,
                                    Model model) {
        String username = userDetails.getUsername();
        UserDto currentUser = authService.getCurrentUser(username);
        FitnessProfileDto profile = null;
        try {
            profile = profileService.getProfileForUser(username);
        } catch (ResourceNotFoundException ignored) {
            // Optional profile
        }

        List<RecommendedWorkoutDto> recommendations = workoutService.getRecommendationsForUser(username);
        int safeIndex = recommendations.isEmpty() ? 0 : Math.max(0, Math.min(planIndex, recommendations.size() - 1));
        RecommendedWorkoutDto activePlan = recommendations.isEmpty() ? null : recommendations.get(safeIndex);

        if (generatedIndex != null && generatorService != null) {
            List<RecommendedWorkoutDto> generatedPlans = generatorService.generateAdditionalWorkoutsForUser(username);
            if (!generatedPlans.isEmpty()) {
                int safeGenIndex = Math.max(0, Math.min(generatedIndex, generatedPlans.size() - 1));
                activePlan = generatedPlans.get(safeGenIndex);
            }
        }

        boolean workoutCompletedToday = currentUser != null
                && dailyTaskService.isWorkoutCompletedToday(currentUser.getId());

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("profile", profile);
        model.addAttribute("activePage", "workouts");
        model.addAttribute("pageTitle", "Active Workout");
        model.addAttribute("recommendations", recommendations);
        model.addAttribute("activePlan", activePlan);
        model.addAttribute("planIndex", safeIndex);
        model.addAttribute("workoutCompletedToday", workoutCompletedToday);
        model.addAttribute("todayWorkoutPoints", DailyTaskService.POINTS_WORKOUT);
        return "web/active-workout";
    }

    @PostMapping("/workouts/active/complete")
    public Object completeActiveWorkout(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "title", required = false) String title,
            @RequestParam(name = "workoutType", required = false) String workoutType,
            @RequestParam(name = "durationMin", required = false) Integer durationMin,
            @RequestParam(name = "caloriesBurned", required = false) Integer caloriesBurned,
            @RequestParam(name = "verificationMethod", required = false) String verificationMethod,
            @RequestParam(name = "verificationSummary", required = false) String verificationSummary,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes) {

        String accept = request.getHeader("Accept");
        String requestedWith = request.getHeader("X-Requested-With");
        boolean wantsJson = (accept != null && accept.contains("application/json"))
                || "XMLHttpRequest".equalsIgnoreCase(requestedWith);

        TaskCompletionResultDto result;
        try {
            result = dailyTaskService.completeRecommendedWorkout(
                    userDetails.getUsername(), title, workoutType, durationMin, caloriesBurned,
                    verificationMethod, verificationSummary);
        } catch (InvalidRequestException ex) {
            if (wantsJson) {
                return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
            }
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/workouts";
        }

        if (wantsJson) {
            return ResponseEntity.ok(ApiResponse.success(result.getMessage(), result));
        }

        if (result.isDuplicate()) {
            redirectAttributes.addFlashAttribute("infoMessage", result.getMessage());
        } else {
            redirectAttributes.addFlashAttribute("successMessage", result.getMessage());
            redirectAttributes.addFlashAttribute("pointsAwarded", result.getPointsAwarded());
        }
        return "redirect:/workouts";
    }

    @PostMapping("/workouts/complete-recommended")
    public String completeRecommendedWorkout(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "title", required = false) String title,
            @RequestParam(name = "workoutType", required = false) String workoutType,
            @RequestParam(name = "durationMin", required = false) Integer durationMin,
            @RequestParam(name = "caloriesBurned", required = false) Integer caloriesBurned,
            RedirectAttributes redirectAttributes) {

        try {
            TaskCompletionResultDto result = dailyTaskService.completeRecommendedWorkout(
                    userDetails.getUsername(), title, workoutType, durationMin, caloriesBurned);

            if (result.isDuplicate()) {
                redirectAttributes.addFlashAttribute("infoMessage", result.getMessage());
            } else {
                redirectAttributes.addFlashAttribute("successMessage", result.getMessage());
                redirectAttributes.addFlashAttribute("pointsAwarded", result.getPointsAwarded());
            }
        } catch (InvalidRequestException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/workouts";
    }

    @PostMapping("/workouts/log")
    public String logWorkout(@AuthenticationPrincipal UserDetails userDetails,
                             @Valid @ModelAttribute("workoutLogRequest") WorkoutLogRequest workoutLogRequest,
                             BindingResult bindingResult,
                             RedirectAttributes redirectAttributes,
                             Model model) {
        if (bindingResult.hasErrors()) {
            populateWorkoutModel(userDetails.getUsername(), model);
            return "web/workouts";
        }

        workoutService.logWorkout(userDetails.getUsername(), workoutLogRequest);
        redirectAttributes.addFlashAttribute("successMessage", "Workout session logged to your history.");
        return "redirect:/workouts";
    }

    @PostMapping("/workouts/{id}/delete")
    public String deleteWorkout(@AuthenticationPrincipal UserDetails userDetails,
                                @PathVariable("id") Long id,
                                RedirectAttributes redirectAttributes) {
        workoutService.deleteWorkout(userDetails.getUsername(), id);
        redirectAttributes.addFlashAttribute("successMessage", "Workout log removed.");
        return "redirect:/workouts";
    }

    private void populateWorkoutModel(String username, Model model) {
        UserDto currentUser = authService.getCurrentUser(username);
        FitnessProfileDto profile = null;
        try {
            profile = profileService.getProfileForUser(username);
        } catch (ResourceNotFoundException ignored) {
            // Optional profile
        }

        boolean workoutCompletedToday = currentUser != null
                && dailyTaskService.isWorkoutCompletedToday(currentUser.getId());

        model.addAttribute("currentUser", currentUser);
        model.addAttribute("profile", profile);
        model.addAttribute("activePage", "workouts");
        model.addAttribute("pageTitle", "Workouts");
        model.addAttribute("workoutCategories", WORKOUT_CATEGORIES);
        model.addAttribute("recommendations", workoutService.getRecommendationsForUser(username));
        model.addAttribute("workoutSummary", workoutService.getWorkoutSummary(username));
        model.addAttribute("workoutHistory", workoutService.getWorkoutHistory(username));
        model.addAttribute("workoutCompletedToday", workoutCompletedToday);
        model.addAttribute("todayWorkoutPoints", DailyTaskService.POINTS_WORKOUT);
    }
}
