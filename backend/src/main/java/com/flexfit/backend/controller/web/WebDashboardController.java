package com.flexfit.backend.controller.web;

import com.flexfit.backend.dto.request.MealCompletionRequest;
import com.flexfit.backend.dto.request.ProfileUpdateRequest;
import com.flexfit.backend.dto.response.FitnessProfileDto;
import com.flexfit.backend.dto.response.TaskCompletionResultDto;
import com.flexfit.backend.dto.response.TodayTasksSummaryDto;
import com.flexfit.backend.dto.response.UserDto;
import com.flexfit.backend.dto.response.WorkoutSummaryDto;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.service.AuthService;
import com.flexfit.backend.service.ChallengeService;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.NutritionService;
import com.flexfit.backend.service.ProfileService;
import com.flexfit.backend.service.WorkoutService;
import jakarta.validation.Valid;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

@Controller
public class WebDashboardController {

    private final AuthService authService;
    private final ProfileService profileService;
    private final WorkoutService workoutService;
    private final NutritionService nutritionService;
    private final ChallengeService challengeService;
    private final DailyTaskService dailyTaskService;

    public WebDashboardController(AuthService authService,
                                   ProfileService profileService,
                                   WorkoutService workoutService,
                                   NutritionService nutritionService,
                                   ChallengeService challengeService,
                                   DailyTaskService dailyTaskService) {
        this.authService = authService;
        this.profileService = profileService;
        this.workoutService = workoutService;
        this.nutritionService = nutritionService;
        this.challengeService = challengeService;
        this.dailyTaskService = dailyTaskService;
    }

    @GetMapping("/dashboard")
    public String dashboard(@AuthenticationPrincipal UserDetails userDetails, Model model) {
        ProfileService.UserProfileContext ctx = profileService.getUserProfileContext(userDetails.getUsername());
        FitnessProfileDto profile = ctx.profileDto();
        model.addAttribute("currentUser", ctx.userDto());
        model.addAttribute("profile", profile);
        model.addAttribute("activePage", "dashboard");
        model.addAttribute("pageTitle", "Dashboard");

        WorkoutSummaryDto workoutSummary = workoutService.getWorkoutSummary(ctx.user());
        model.addAttribute("workoutSummary", workoutSummary);
        model.addAttribute("nutritionSummary", nutritionService.getDailySummary(
                ctx.user(), ctx.profile(), LocalDate.now(), (long) workoutSummary.getWeeklyWorkouts()));
        model.addAttribute("challengesOverview", challengeService.getChallengesOverview(ctx.user()));

        TodayTasksSummaryDto todayTasks = dailyTaskService.getTodayTasksSummary(ctx.user(), ctx.profile());
        model.addAttribute("todayTasks", todayTasks);

        if (profile != null) {
            int completion = profile.getProfileCompletionPercentage() != null
                    ? profile.getProfileCompletionPercentage()
                    : 0;
            model.addAttribute("completionPercentage", completion);
            model.addAttribute("completionSubtitle",
                    completion >= 100
                            ? "Your fitness profile is complete!"
                            : completion + "% Profile Completed");
            model.addAttribute("bmiCategory", resolveBmiCategory(profile.getBmi()));
            model.addAttribute("weightDelta", resolveWeightDelta(
                    profile.getCurrentWeightKg(), profile.getTargetWeightKg()));
        } else {
            model.addAttribute("completionPercentage", 0);
            model.addAttribute("completionSubtitle", "0% Profile Completed");
            model.addAttribute("bmiCategory", "--");
            model.addAttribute("weightDelta", null);
        }

        return "web/dashboard";
    }

    @PostMapping("/dashboard/tasks/complete-workout")
    public String completeWorkoutFromDashboard(
            @AuthenticationPrincipal UserDetails userDetails,
            RedirectAttributes redirectAttributes) {
        TaskCompletionResultDto result = dailyTaskService.completeRecommendedWorkout(
                userDetails.getUsername(), null, null, null, null);
        if (result.isDuplicate()) {
            redirectAttributes.addFlashAttribute("infoMessage", result.getMessage());
        } else {
            redirectAttributes.addFlashAttribute("successMessage", result.getMessage());
        }
        return "redirect:/dashboard";
    }

    @PostMapping("/dashboard/tasks/complete-meal")
    public String completeMealFromDashboard(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @ModelAttribute MealCompletionRequest request,
            BindingResult bindingResult,
            RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            String msg = bindingResult.getFieldErrors().isEmpty()
                    ? "Invalid meal completion values."
                    : bindingResult.getFieldErrors().get(0).getDefaultMessage();
            redirectAttributes.addFlashAttribute("errorMessage", msg);
            return "redirect:/dashboard";
        }
        if (request.getConfirmed() == null || !request.getConfirmed()) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Confirmation required: please confirm you consumed this meal.");
            return "redirect:/dashboard";
        }
        TaskCompletionResultDto result = dailyTaskService.completeRecommendedMeal(
                userDetails.getUsername(), request);
        if (result.isDuplicate()) {
            redirectAttributes.addFlashAttribute("infoMessage", result.getMessage());
        } else {
            redirectAttributes.addFlashAttribute("successMessage", result.getMessage());
        }
        return "redirect:/dashboard";
    }

    @GetMapping("/profile")
    public String profile(@AuthenticationPrincipal UserDetails userDetails, Model model) {
        populateUserContext(userDetails, model, "profile", "Fitness Profile");
        return "web/profile";
    }

    @GetMapping("/profile/edit")
    public String editProfilePage(@AuthenticationPrincipal UserDetails userDetails, Model model) {
        FitnessProfileDto profile = populateUserContext(userDetails, model, "profile", "Edit Fitness Profile");
        if (!model.containsAttribute("profileUpdateRequest")) {
            model.addAttribute("profileUpdateRequest", mapToUpdateRequest(profile));
        }
        populateProfileOptions(model);
        return "web/edit-profile";
    }

    @PostMapping("/profile/edit")
    public String handleEditProfile(@AuthenticationPrincipal UserDetails userDetails,
                                    @Valid @ModelAttribute("profileUpdateRequest") ProfileUpdateRequest request,
                                    BindingResult bindingResult,
                                    RedirectAttributes redirectAttributes,
                                    Model model) {
        if (bindingResult.hasErrors()) {
            populateUserContext(userDetails, model, "profile", "Edit Fitness Profile");
            populateProfileOptions(model);
            return "web/edit-profile";
        }

        profileService.updateProfileForUser(userDetails.getUsername(), request);
        redirectAttributes.addFlashAttribute("successMessage", "Your fitness profile has been updated.");
        return "redirect:/profile";
    }

    @GetMapping("/settings")
    public String settings(@AuthenticationPrincipal UserDetails userDetails, Model model) {
        populateUserContext(userDetails, model, "settings", "Settings");
        return "web/settings";
    }

    private FitnessProfileDto populateUserContext(UserDetails userDetails,
                                                  Model model,
                                                  String activePage,
                                                  String pageTitle) {
        UserDto currentUser = authService.getCurrentUser(userDetails.getUsername());
        FitnessProfileDto profile = null;
        try {
            profile = profileService.getProfileForUser(userDetails.getUsername());
        } catch (ResourceNotFoundException ignored) {
            // Leave profile null so views can render empty states
        }
        model.addAttribute("currentUser", currentUser);
        model.addAttribute("profile", profile);
        model.addAttribute("activePage", activePage);
        model.addAttribute("pageTitle", pageTitle);
        return profile;
    }

    private ProfileUpdateRequest mapToUpdateRequest(FitnessProfileDto profile) {
        ProfileUpdateRequest req = new ProfileUpdateRequest();
        if (profile == null) {
            return req;
        }
        req.setAge(profile.getAge());
        req.setGender(profile.getGender());
        req.setDistrict(profile.getDistrict());
        req.setState(profile.getState());
        req.setHeightCm(profile.getHeightCm());
        req.setCurrentWeightKg(profile.getCurrentWeightKg());
        req.setTargetWeightKg(profile.getTargetWeightKg());
        req.setFitnessGoal(profile.getFitnessGoal());
        req.setExperienceLevel(profile.getExperienceLevel());
        req.setWorkoutLocation(profile.getWorkoutLocation());
        req.setAvailableEquipment(profile.getAvailableEquipment());
        req.setPreferredWorkoutDurationMin(profile.getPreferredWorkoutDurationMin());
        req.setDietPreference(profile.getDietPreference());
        req.setFoodAllergies(profile.getFoodAllergies());
        req.setDietaryRestrictions(profile.getDietaryRestrictions());
        req.setInjuriesLimitations(profile.getInjuriesLimitations());
        return req;
    }

    private void populateProfileOptions(Model model) {
        model.addAttribute("genders", WebFormOptions.GENDERS);
        model.addAttribute("fitnessGoals", WebFormOptions.FITNESS_GOALS);
        model.addAttribute("experienceLevels", WebFormOptions.EXPERIENCE_LEVELS);
        model.addAttribute("workoutLocations", WebFormOptions.WORKOUT_LOCATIONS);
        model.addAttribute("equipmentOptions", WebFormOptions.EQUIPMENT_OPTIONS);
        model.addAttribute("workoutDurations", WebFormOptions.WORKOUT_DURATIONS);
        model.addAttribute("dietPreferences", WebFormOptions.DIET_PREFERENCES);
    }

    private String resolveBmiCategory(BigDecimal bmi) {
        if (bmi == null || bmi.compareTo(BigDecimal.ZERO) <= 0) {
            return "--";
        }
        double value = bmi.doubleValue();
        if (value < 18.5) {
            return "Underweight";
        }
        if (value < 25.0) {
            return "Normal";
        }
        if (value < 30.0) {
            return "Overweight";
        }
        return "Obese";
    }

    private BigDecimal resolveWeightDelta(BigDecimal currentWeight, BigDecimal targetWeight) {
        if (currentWeight == null || targetWeight == null) {
            return null;
        }
        return targetWeight.subtract(currentWeight).setScale(1, RoundingMode.HALF_UP);
    }
}
