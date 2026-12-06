package com.flexfit.backend;

import com.flexfit.backend.dto.response.BonusTaskDto;
import com.flexfit.backend.dto.response.CoachOverviewDto;
import com.flexfit.backend.dto.response.LeaderboardResponseDto;
import com.flexfit.backend.entity.DailyBonusTask;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.repository.DailyBonusTaskRepository;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import com.flexfit.backend.service.CoachService;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.LeaderboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CoachServiceTest {

    @Autowired
    private CoachService coachService;

    @Autowired
    private DailyTaskService dailyTaskService;

    @Autowired
    private LeaderboardService leaderboardService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private WorkoutLogRepository workoutLogRepository;

    @Autowired
    private NutritionLogRepository nutritionLogRepository;

    @Autowired
    private DailyBonusTaskRepository dailyBonusTaskRepository;

    @Autowired
    private DailyTaskCompletionRepository dailyTaskCompletionRepository;

    @Autowired
    private UserChallengeRepository userChallengeRepository;

    private User athleteA;
    private User athleteB;

    @BeforeEach
    void setUp() {
        athleteA = userRepository.save(new User("Athlete Alpha", "coach_alpha", "coach_alpha@example.com", "hash"));
        athleteB = userRepository.save(new User("Athlete Beta", "coach_beta", "coach_beta@example.com", "hash"));

        FitnessProfile profile = new FitnessProfile();
        profile.setUser(athleteA);
        profile.setAge(26);
        profile.setGender("Female");
        profile.setDistrict("Pune");
        profile.setState("Maharashtra");
        profile.setHeightCm(new BigDecimal("164"));
        profile.setCurrentWeightKg(new BigDecimal("62"));
        profile.setTargetWeightKg(new BigDecimal("58"));
        profile.setFitnessGoal("Weight loss");
        profile.setExperienceLevel("Beginner");
        profile.setWorkoutLocation("Home");
        profile.setAvailableEquipment("Bodyweight");
        profile.setPreferredWorkoutDurationMin(30);
        profile.setDietPreference("Vegetarian");
        fitnessProfileRepository.save(profile);

        WorkoutLog w = new WorkoutLog();
        w.setUser(athleteA);
        w.setTitle("Morning Circuit");
        w.setWorkoutType("HIIT");
        w.setDurationMin(30);
        w.setCaloriesBurned(240);
        w.setCompletedAt(LocalDateTime.now().minusDays(1));
        workoutLogRepository.save(w);

        NutritionLog n = new NutritionLog();
        n.setUser(athleteA);
        n.setMealName("Moong Dal Bowl");
        n.setMealType("Lunch");
        n.setCalories(420);
        n.setProteinG(new BigDecimal("18.00"));
        n.setCarbsG(new BigDecimal("58.00"));
        n.setFatsG(new BigDecimal("8.00"));
        n.setLoggedDate(LocalDate.now());
        nutritionLogRepository.save(n);
    }

    @Test
    @DisplayName("Bonus task generation is idempotent per user and date")
    void testIdempotentBonusTaskGeneration() {
        LocalDate today = LocalDate.now();
        CoachOverviewDto first = coachService.getDailyCoachOverview(athleteA.getUsername(), today);
        CoachOverviewDto second = coachService.getDailyCoachOverview(athleteA.getUsername(), today);

        assertFalse(first.getBonusTasks().isEmpty());
        assertEquals(first.getBonusTasks().size(), second.getBonusTasks().size());
        List<DailyBonusTask> persisted = dailyBonusTaskRepository
                .findByUserIdAndTaskDateOrderByIdAsc(athleteA.getId(), today);
        assertEquals(first.getBonusTasks().size(), persisted.size());
    }

    @Test
    @DisplayName("Completing a bonus task is idempotent, awards zero points, and never alters core tasks or leaderboard")
    void testCompleteBonusTaskZeroPointsAndStrictIsolation() {
        LocalDate today = LocalDate.now();
        dailyTaskService.completeRecommendedWorkout(athleteB.getUsername(), "Starter", "Strength", 30, 200);

        long pointsTodayBefore = dailyTaskService.getPointsEarnedToday(athleteA.getId(), today);
        long totalPointsBefore = dailyTaskService.getTotalPointsForUser(athleteA.getId());
        long coreCompletionsBefore = dailyTaskCompletionRepository.count();
        long userChallengesBefore = userChallengeRepository.count();
        LeaderboardResponseDto leaderboardBefore = leaderboardService.getLeaderboard(athleteA.getUsername(), "global");

        CoachOverviewDto overview = coachService.getDailyCoachOverview(athleteA.getUsername(), today);
        BonusTaskDto target = overview.getBonusTasks().get(0);
        assertFalse(target.isCompleted());
        assertEquals(0, target.getPointsAwarded());

        BonusTaskDto completed = coachService.completeBonusTask(athleteA.getUsername(), target.getId());
        assertTrue(completed.isCompleted());
        assertNotNull(completed.getCompletedAt());
        assertEquals(0, completed.getPointsAwarded());

        // Duplicate completion is idempotent and preserves original timestamp
        BonusTaskDto duplicate = coachService.completeBonusTask(athleteA.getUsername(), target.getId());
        assertTrue(duplicate.isCompleted());
        assertEquals(completed.getCompletedAt(), duplicate.getCompletedAt());
        assertEquals(0, duplicate.getPointsAwarded());

        assertEquals(pointsTodayBefore, dailyTaskService.getPointsEarnedToday(athleteA.getId(), today));
        assertEquals(totalPointsBefore, dailyTaskService.getTotalPointsForUser(athleteA.getId()));
        assertEquals(coreCompletionsBefore, dailyTaskCompletionRepository.count());
        assertEquals(userChallengesBefore, userChallengeRepository.count());

        LeaderboardResponseDto leaderboardAfter = leaderboardService.getLeaderboard(athleteA.getUsername(), "global");
        assertNotNull(leaderboardBefore.getCurrentUserEntry());
        assertNotNull(leaderboardAfter.getCurrentUserEntry());
        assertEquals(leaderboardBefore.getCurrentUserEntry().getRank(), leaderboardAfter.getCurrentUserEntry().getRank());
        assertEquals(leaderboardBefore.getCurrentUserEntry().getTotalPoints(), leaderboardAfter.getCurrentUserEntry().getTotalPoints());
    }

    @Test
    @DisplayName("User ownership validation prevents completing another user's bonus task")
    void testBonusTaskOwnershipValidation() {
        LocalDate today = LocalDate.now();
        CoachOverviewDto overviewA = coachService.getDailyCoachOverview(athleteA.getUsername(), today);
        Long taskIdOwnedByA = overviewA.getBonusTasks().get(0).getId();

        assertThrows(ResourceNotFoundException.class,
                () -> coachService.completeBonusTask(athleteB.getUsername(), taskIdOwnedByA));

        DailyBonusTask stillPending = dailyBonusTaskRepository.findById(taskIdOwnedByA).orElseThrow();
        assertFalse(stillPending.isCompleted());
    }
}
