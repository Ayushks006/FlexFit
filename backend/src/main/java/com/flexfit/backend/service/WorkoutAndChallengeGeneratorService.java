package com.flexfit.backend.service;

import com.flexfit.backend.dto.response.ChallengeViewDto;
import com.flexfit.backend.dto.response.ChallengesOverviewDto;
import com.flexfit.backend.dto.response.CoachOverviewDto;
import com.flexfit.backend.dto.response.RecommendedWorkoutDto;
import com.flexfit.backend.dto.response.WorkoutChallengeGeneratorDto;
import com.flexfit.backend.dto.response.WorkoutChallengeGeneratorDto.SuggestedChallengeDto;
import com.flexfit.backend.dto.response.WorkoutExerciseDto;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Generates additional personalized workout plans and ranks server-approved challenges
 * by reusing FitnessProfile, WorkoutLog history, CoachService, WorkoutRecommendationEngine,
 * and ChallengeService. Never invents unsupported equipment or arbitrary point values.
 */
@Service
public class WorkoutAndChallengeGeneratorService {

    private final UserRepository userRepository;
    private final FitnessProfileRepository fitnessProfileRepository;
    private final WorkoutLogRepository workoutLogRepository;
    private final WorkoutRecommendationEngine workoutRecommendationEngine;
    private final CoachService coachService;
    private final ChallengeService challengeService;

    public WorkoutAndChallengeGeneratorService(UserRepository userRepository,
                                               FitnessProfileRepository fitnessProfileRepository,
                                               WorkoutLogRepository workoutLogRepository,
                                               WorkoutRecommendationEngine workoutRecommendationEngine,
                                               CoachService coachService,
                                               ChallengeService challengeService) {
        this.userRepository = userRepository;
        this.fitnessProfileRepository = fitnessProfileRepository;
        this.workoutLogRepository = workoutLogRepository;
        this.workoutRecommendationEngine = workoutRecommendationEngine;
        this.coachService = coachService;
        this.challengeService = challengeService;
    }

    // Intentionally non-transactional: delegates DB work to CoachService/ChallengeService so MlCoachClient HTTP runs outside any DB connection.
    public WorkoutChallengeGeneratorDto generateForUser(String username) {
        User user = findUser(username);
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        List<WorkoutLog> recentWorkouts = workoutLogRepository
                .findByUserIdAndCompletedAtBetweenOrderByCompletedAtDesc(
                        user.getId(), LocalDateTime.now().minusDays(14), LocalDateTime.now());

        CoachOverviewDto coachOverview = coachService.getDailyCoachOverview(username);
        ChallengesOverviewDto challengesOverview = challengeService.getChallengesOverview(username);

        List<RecommendedWorkoutDto> existingPlans = workoutRecommendationEngine.recommend(profile);
        List<RecommendedWorkoutDto> generatedWorkouts = generateAdditionalWorkouts(profile, recentWorkouts, existingPlans);
        List<SuggestedChallengeDto> suggestedChallenges = buildPersonalizedChallenges(profile, recentWorkouts, challengesOverview);

        WorkoutChallengeGeneratorDto dto = new WorkoutChallengeGeneratorDto();
        dto.setMlEnriched(coachOverview.isMlEnrichmentAvailable());
        dto.setSummary(buildConciseSummary(profile, recentWorkouts, coachOverview));
        dto.setGeneratedWorkouts(generatedWorkouts);
        dto.setSuggestedChallenges(suggestedChallenges);
        return dto;
    }

    @Transactional(readOnly = true)
    public List<RecommendedWorkoutDto> generateAdditionalWorkoutsForUser(String username) {
        User user = findUser(username);
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        List<WorkoutLog> recentWorkouts = workoutLogRepository
                .findByUserIdAndCompletedAtBetweenOrderByCompletedAtDesc(
                        user.getId(), LocalDateTime.now().minusDays(14), LocalDateTime.now());
        List<RecommendedWorkoutDto> existingPlans = workoutRecommendationEngine.recommend(profile);
        return generateAdditionalWorkouts(profile, recentWorkouts, existingPlans);
    }

    private List<RecommendedWorkoutDto> generateAdditionalWorkouts(FitnessProfile profile,
                                                                   List<WorkoutLog> recentWorkouts,
                                                                   List<RecommendedWorkoutDto> existingPlans) {
        String goal = profile != null && profile.getFitnessGoal() != null
                ? profile.getFitnessGoal().trim()
                : "General fitness";
        String level = profile != null && profile.getExperienceLevel() != null
                ? profile.getExperienceLevel().trim()
                : "Beginner";
        String location = profile != null && profile.getWorkoutLocation() != null
                ? profile.getWorkoutLocation().trim()
                : "Home";
        int preferredDuration = profile != null && profile.getPreferredWorkoutDurationMin() != null
                ? Math.max(15, Math.min(120, profile.getPreferredWorkoutDurationMin()))
                : 35;
        double weightKg = profile != null && profile.getCurrentWeightKg() != null
                ? profile.getCurrentWeightKg().doubleValue()
                : 70.0;
        String injuriesRaw = profile != null && profile.getInjuriesLimitations() != null
                ? profile.getInjuriesLimitations().trim()
                : "";

        Set<String> equipment = parseEquipment(profile != null ? profile.getAvailableEquipment() : null, location);
        Limits limits = Limits.from(injuriesRaw);
        String safetyNote = injuriesRaw.isBlank()
                ? "Adjusted to your equipment and experience level. Warm up 5 minutes before starting."
                : "Adapted for your recorded limitation (\"" + injuriesRaw + "\"). Stop any movement that causes discomfort.";

        Set<String> existingNames = existingPlans.stream()
                .map(RecommendedWorkoutDto::getName)
                .collect(Collectors.toSet());

        boolean recentStrength = recentWorkouts.stream()
                .anyMatch(w -> w.getWorkoutType() != null && w.getWorkoutType().toLowerCase(Locale.ROOT).contains("strength"));
        boolean recentCardio = recentWorkouts.stream()
                .anyMatch(w -> w.getWorkoutType() != null
                        && (w.getWorkoutType().toLowerCase(Locale.ROOT).contains("cardio")
                        || w.getWorkoutType().toLowerCase(Locale.ROOT).contains("hiit")));

        List<RecommendedWorkoutDto> result = new ArrayList<>();

        // 1. Complementary session based on recent workout history
        int compDuration = Math.min(45, Math.max(20, preferredDuration));
        RecommendedWorkoutDto complementary;
        if (recentStrength && !recentCardio) {
            complementary = buildConditioningMixPlan(level, location, compDuration, weightKg, equipment, limits, safetyNote);
        } else {
            complementary = buildBalancedStrengthPlan(goal, level, location, compDuration, weightKg, equipment, limits, safetyNote);
        }
        if (!existingNames.contains(complementary.getName())) {
            result.add(complementary);
        }

        // 2. Express 20-minute session for busy days
        int expressDuration = Math.min(25, Math.max(15, preferredDuration - 10));
        RecommendedWorkoutDto express = buildExpressStarterPlan(goal, level, expressDuration, weightKg, equipment, limits, safetyNote);
        if (!existingNames.contains(express.getName())) {
            result.add(express);
        }

        // 3. Joint-friendly Core & Posture session
        int coreDuration = 20;
        RecommendedWorkoutDto corePlan = buildCoreAndPosturePlan(level, coreDuration, weightKg, limits, safetyNote);
        if (!existingNames.contains(corePlan.getName())) {
            result.add(corePlan);
        }

        return result;
    }

    private RecommendedWorkoutDto buildBalancedStrengthPlan(String goal, String level, String location, int duration,
                                                            double weightKg, Set<String> equipment, Limits limits, String safetyNote) {
        String setsReps = level.equalsIgnoreCase("Beginner") ? "3 x 10 reps" : "3 x 12 reps";
        String rest = level.equalsIgnoreCase("Beginner") ? "60s" : "45s";

        List<WorkoutExerciseDto> exercises = new ArrayList<>();
        if (equipment.contains("dumbbells")) {
            exercises.add(new WorkoutExerciseDto("Dumbbell Floor Press", setsReps, rest,
                    limits.shoulder ? "Keep elbows at 45 degrees with light load." : "Lower dumbbells with a 2-second controlled tempo."));
            exercises.add(new WorkoutExerciseDto("Single-Arm Dumbbell Row", setsReps, rest,
                    limits.back ? "Support chest on a sturdy bench or chair." : "Pull elbow toward your hip and pause briefly."));
        } else if (equipment.contains("resistance bands")) {
            exercises.add(new WorkoutExerciseDto("Resistance Band Chest Press", setsReps, rest,
                    "Anchor band behind upper back and press smoothly."));
            exercises.add(new WorkoutExerciseDto("Seated Resistance Band Row", setsReps, rest,
                    "Sit tall and squeeze shoulder blades together."));
        } else {
            exercises.add(new WorkoutExerciseDto(
                    limits.wrist || limits.shoulder ? "Wall Push-Up" : "Incline Push-Up",
                    setsReps, rest, "Keep torso rigid from head to heels."));
            exercises.add(new WorkoutExerciseDto("Prone Y-T-W Back Activation", "3 x 10 reps", "45s",
                    "Lift arms gently without arching your lower back."));
        }

        if (limits.knee || limits.ankle) {
            exercises.add(new WorkoutExerciseDto("Glute Bridge", setsReps, rest,
                    "Drive through heels without flexing knees deeply."));
        } else {
            exercises.add(new WorkoutExerciseDto(
                    equipment.contains("dumbbells") ? "Dumbbell Goblet Squat" : "Bodyweight Squat",
                    setsReps, rest, "Sit hips back smoothly and keep chest upright."));
        }

        exercises.add(buildSafeCoreExercise(limits, "3 x 30s", "30s"));

        return new RecommendedWorkoutDto(
                "Generated Strength & Stability (" + location + ")",
                "Strength",
                "Tailored around your " + goal.toLowerCase(Locale.ROOT) + " goal using only your available equipment.",
                duration,
                level,
                workoutRecommendationEngine.estimateCalories("Strength", duration, BigDecimal.valueOf(weightKg)),
                exercises,
                safetyNote
        );
    }

    private RecommendedWorkoutDto buildConditioningMixPlan(String level, String location, int duration,
                                                             double weightKg, Set<String> equipment, Limits limits, String safetyNote) {
        List<WorkoutExerciseDto> exercises = new ArrayList<>();
        if (equipment.contains("cardio machine")) {
            exercises.add(new WorkoutExerciseDto("Stationary Bike or Elliptical Intervals", "5 x 60s brisk / 60s easy", "60s",
                    limits.knee ? "Keep resistance light and cadence smooth." : "Push pace during brisk intervals."));
        } else if (limits.knee || limits.ankle) {
            exercises.add(new WorkoutExerciseDto("Seated Shadow Boxing", "4 x 45s", "30s",
                    "Keep shoulders relaxed and briskly punch forward."));
        } else {
            exercises.add(new WorkoutExerciseDto("Low-Impact Marching & Step Jacks", "4 x 45s", "30s",
                    "Steady rhythm without jumping impact."));
        }

        exercises.add(new WorkoutExerciseDto(
                limits.wrist || limits.shoulder ? "Standing Wall Push-Up" : "Standard or Knee Push-Up",
                "3 x 10 reps", "45s", "Breathe out as you press away."));
        exercises.add(buildSafeCoreExercise(limits, "3 x 30s", "30s"));

        return new RecommendedWorkoutDto(
                "Generated Conditioning Mix (" + location + ")",
                "Cardio",
                "Complements recent strength sessions with heart-rate conditioning and low joint stress.",
                duration,
                level,
                workoutRecommendationEngine.estimateCalories("Cardio", duration, BigDecimal.valueOf(weightKg)),
                exercises,
                safetyNote
        );
    }

    private RecommendedWorkoutDto buildExpressStarterPlan(String goal, String level, int duration,
                                                            double weightKg, Set<String> equipment, Limits limits, String safetyNote) {
        List<WorkoutExerciseDto> exercises = new ArrayList<>();
        exercises.add(new WorkoutExerciseDto(
                limits.knee || limits.ankle ? "Glute Bridge March" : "Tempo Bodyweight Squat",
                "3 x 12 reps", "40s", "Control both the lowering and lifting phases."));
        exercises.add(new WorkoutExerciseDto(
                limits.wrist || limits.shoulder ? "Standing Scapular Wall Slides" : "Incline Push-Up",
                "3 x 10 reps", "40s", "Keep shoulders down away from your ears."));
        if (equipment.contains("resistance bands")) {
            exercises.add(new WorkoutExerciseDto("Band Pull-Apart", "3 x 12 reps", "35s",
                    "Pull band to chest height with straight arms."));
        } else {
            exercises.add(new WorkoutExerciseDto("Alternating Reverse Reach / Superman", "3 x 10 reps", "35s",
                    "Move slowly and keep neck neutral."));
        }

        return new RecommendedWorkoutDto(
                "Express 20-Min Focus Circuit",
                "Full Body",
                "Time-efficient session built for " + goal.toLowerCase(Locale.ROOT) + " when your schedule is tight.",
                duration,
                level,
                workoutRecommendationEngine.estimateCalories("Full Body", duration, BigDecimal.valueOf(weightKg)),
                exercises,
                safetyNote
        );
    }

    private RecommendedWorkoutDto buildCoreAndPosturePlan(String level, int duration, double weightKg,
                                                           Limits limits, String safetyNote) {
        List<WorkoutExerciseDto> exercises = new ArrayList<>();
        exercises.add(buildSafeCoreExercise(limits, "3 x 30s", "30s"));
        exercises.add(new WorkoutExerciseDto("Thoracic Open-Book Rotation", "2 x 8 per side", "20s",
                "Rotate gently through your upper back without forcing range."));
        exercises.add(new WorkoutExerciseDto("Cat-Cow Mobility Flow", "2 x 10 reps", "20s",
                "Sync gentle spinal flexion and extension with slow breathing."));
        exercises.add(new WorkoutExerciseDto(
                limits.knee ? "Seated Hamstring Stretch" : "Standing Calf & Hip Flexor Stretch",
                "2 x 30s per side", "15s", "Hold at a mild, comfortable stretch."));

        return new RecommendedWorkoutDto(
                "Core, Posture & Active Recovery",
                "Mobility",
                "Low-impact core stability and joint mobility to support recovery between heavier days.",
                duration,
                level,
                workoutRecommendationEngine.estimateCalories("Mobility", duration, BigDecimal.valueOf(weightKg)),
                exercises,
                safetyNote
        );
    }

    private WorkoutExerciseDto buildSafeCoreExercise(Limits limits, String setsReps, String rest) {
        if (limits.wrist || limits.shoulder) {
            return new WorkoutExerciseDto("Dead Bug Core Control", setsReps, rest,
                    "Zero wrist or shoulder load; keep lower back pressed gently into the mat.");
        }
        if (limits.back) {
            return new WorkoutExerciseDto("Bird-Dog Stability Hold", setsReps, rest,
                    "Keep spine neutral and extend opposite arm and leg smoothly.");
        }
        return new WorkoutExerciseDto("Forearm Plank", setsReps, rest,
                "Brace core and glutes evenly without letting hips sag.");
    }

    private List<SuggestedChallengeDto> buildPersonalizedChallenges(FitnessProfile profile,
                                                                      List<WorkoutLog> recentWorkouts,
                                                                      ChallengesOverviewDto overview) {
        if (overview == null || overview.getChallenges() == null) {
            return List.of();
        }
        String goal = profile != null && profile.getFitnessGoal() != null
                ? profile.getFitnessGoal().trim().toLowerCase(Locale.ROOT)
                : "general fitness";
        String level = profile != null && profile.getExperienceLevel() != null
                ? profile.getExperienceLevel().trim().toLowerCase(Locale.ROOT)
                : "beginner";
        int recentCount = recentWorkouts != null ? recentWorkouts.size() : 0;

        record ScoredChallenge(ChallengeViewDto view, int score, String reason) {}

        List<ScoredChallenge> scored = new ArrayList<>();
        for (ChallengeViewDto c : overview.getChallenges()) {
            int score = 0;
            String cat = c.getCategory() != null ? c.getCategory().toLowerCase(Locale.ROOT) : "";
            List<String> reasons = new ArrayList<>();

            if ("Available".equalsIgnoreCase(c.getStatus())) {
                score += 40;
            } else if ("In Progress".equalsIgnoreCase(c.getStatus())) {
                score += 20;
                reasons.add("In progress (" + c.getProgressCount() + "/" + c.getTargetCount() + ")");
            } else {
                score -= 20;
                reasons.add("Completed");
            }

            if ((goal.contains("weight") || goal.contains("fat")) && (cat.contains("cardio") || cat.contains("weight") || cat.contains("consistency"))) {
                score += 30;
                reasons.add("Matches your weight-loss focus");
            } else if ((goal.contains("muscle") || goal.contains("strength")) && (cat.contains("strength") || cat.contains("consistency"))) {
                score += 30;
                reasons.add("Supports your strength goal");
            } else if (goal.contains("flex") && (cat.contains("flex") || cat.contains("mobility"))) {
                score += 30;
                reasons.add("Matches your mobility goal");
            } else if (cat.contains("consistency") || cat.contains("nutrition")) {
                score += 15;
                reasons.add("Builds steady weekly habits");
            }

            if (level.contains("beginner") && c.getTargetCount() > 0 && c.getTargetCount() <= 5) {
                score += 15;
                reasons.add("Beginner-friendly target");
            } else if (recentCount >= 3 && c.getTargetCount() >= 5) {
                score += 10;
                reasons.add("Fits your active training pace");
            }

            String fitReason = reasons.isEmpty()
                    ? "Server-approved challenge to keep your week structured."
                    : String.join(" · ", reasons);

            scored.add(new ScoredChallenge(c, score, fitReason));
        }

        scored.sort(Comparator.comparingInt(ScoredChallenge::score).reversed()
                .thenComparingLong(sc -> sc.view().getId()));

        List<SuggestedChallengeDto> suggestions = new ArrayList<>();
        int recommendedRemaining = 3;
        for (ScoredChallenge sc : scored) {
            ChallengeViewDto c = sc.view();
            SuggestedChallengeDto item = new SuggestedChallengeDto();
            item.setId(c.getId());
            item.setTitle(c.getTitle());
            item.setDescription(c.getDescription());
            item.setCategory(c.getCategory());
            item.setTargetCount(c.getTargetCount());
            item.setPointsReward(c.getPointsReward());
            item.setStatus(c.getStatus());
            item.setProgressCount(c.getProgressCount());
            item.setProgressPercent(c.getProgressPercent());
            item.setFitReason(sc.reason());

            boolean isRec = recommendedRemaining > 0 && !"Completed".equalsIgnoreCase(c.getStatus());
            item.setRecommended(isRec);
            if (isRec) {
                recommendedRemaining--;
            }
            suggestions.add(item);
        }
        return suggestions;
    }

    private String buildConciseSummary(FitnessProfile profile,
                                       List<WorkoutLog> recentWorkouts,
                                       CoachOverviewDto coachOverview) {
        String goal = profile != null && profile.getFitnessGoal() != null
                ? profile.getFitnessGoal()
                : "General fitness";
        int count = recentWorkouts != null ? recentWorkouts.size() : 0;
        String base = "Plans tailored for " + goal + " (" + count + " session(s) logged in the last 14 days).";
        if (coachOverview != null && coachOverview.getDataAvailability() != null
                && coachOverview.getDataAvailability().isHasInjuriesRecorded()) {
            base += " Exercise selections respect your recorded limitations.";
        }
        return base;
    }

    private Set<String> parseEquipment(String raw, String location) {
        Set<String> set = (raw == null || raw.isBlank())
                ? Set.of()
                : Arrays.stream(raw.split(","))
                        .map(s -> s.trim().toLowerCase(Locale.ROOT))
                        .filter(s -> !s.isEmpty() && !s.equals("none"))
                        .collect(Collectors.toSet());
        if (set.isEmpty() && "Gym".equalsIgnoreCase(location)) {
            return Set.of("dumbbells", "barbell", "bench", "cardio machine");
        }
        return set;
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));
    }

    private record Limits(boolean knee, boolean back, boolean shoulder, boolean wrist, boolean ankle) {
        static Limits from(String raw) {
            if (raw == null || raw.isBlank()) {
                return new Limits(false, false, false, false, false);
            }
            String lower = raw.toLowerCase(Locale.ROOT);
            return new Limits(
                    lower.contains("knee"),
                    lower.contains("back") || lower.contains("spine") || lower.contains("lumbar") || lower.contains("disc"),
                    lower.contains("shoulder") || lower.contains("rotator"),
                    lower.contains("wrist") || lower.contains("carpal"),
                    lower.contains("ankle") || lower.contains("achilles") || lower.contains("foot")
            );
        }
    }
}
