package com.flexfit.backend;

import com.flexfit.backend.dto.response.LeaderboardEntryDto;
import com.flexfit.backend.dto.response.LeaderboardResponseDto;
import com.flexfit.backend.entity.Challenge;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.UserChallenge;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.repository.ChallengeRepository;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import com.flexfit.backend.service.LeaderboardService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class LeaderboardPerformanceTest {

    @Autowired
    private LeaderboardService leaderboardService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private UserChallengeRepository userChallengeRepository;

    @Autowired
    private DailyTaskCompletionRepository dailyTaskCompletionRepository;

    @Autowired
    private WorkoutLogRepository workoutLogRepository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private EntityManager entityManager;

    private List<User> seedUsers(int count, String prefix) {
        Challenge ch = new Challenge();
        ch.setTitle("Perf Challenge " + prefix + "_" + System.nanoTime());
        ch.setDescription("Perf");
        ch.setCategory("Consistency");
        ch.setTargetCount(1);
        ch.setPointsReward(100);
        ch.setActive(true);
        ch = challengeRepository.save(ch);

        List<User> users = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String uname = prefix + "_u" + String.format("%02d", i) + "_" + System.nanoTime();
            User u = userRepository.save(new User("User " + i, uname, uname + "@example.com", "hash"));
            users.add(u);

            // Leave last user without profile to test inverse @OneToOne secondary SELECT behavior
            if (i < count - 1) {
                FitnessProfile fp = new FitnessProfile();
                fp.setUser(u);
                fp.setAge(25 + (i % 10));
                fp.setGender("Male");
                fp.setState(i % 2 == 0 ? "Maharashtra" : "Karnataka");
                fp.setDistrict(i % 4 == 0 ? "Pune" : "Central");
                fp.setHeightCm(new BigDecimal("175"));
                fp.setCurrentWeightKg(new BigDecimal("72"));
                fp.setTargetWeightKg(new BigDecimal("70"));
                fp.setFitnessGoal("Weight loss");
                fp.setExperienceLevel("Beginner");
                fp.setWorkoutLocation("Home");
                fp.setPreferredWorkoutDurationMin(30);
                fp.setDietPreference("Vegetarian");
                fitnessProfileRepository.save(fp);
            }

            // Give users 0 and 1 identical total points (120) to test tie-breaking
            if (i == 0 || i == 1) {
                UserChallenge uc = new UserChallenge();
                uc.setUser(u);
                uc.setChallenge(ch);
                uc.setCompleted(true);
                uc.setProgressCount(1);
                uc.setCompletedAt(LocalDateTime.now());
                userChallengeRepository.save(uc);

                dailyTaskCompletionRepository.save(new DailyTaskCompletion(
                        u, LocalDate.now(), "WORKOUT", "Circuit", 20, null));

                // User 1 gets 2 workouts, User 0 gets 1 workout -> User 1 must rank above User 0 on tie-breaker
                int workouts = (i == 1) ? 2 : 1;
                for (int w = 0; w < workouts; w++) {
                    WorkoutLog wl = new WorkoutLog();
                    wl.setUser(u);
                    wl.setTitle("Run " + w);
                    wl.setWorkoutType("Cardio");
                    wl.setDurationMin(25);
                    wl.setCaloriesBurned(200);
                    wl.setCompletedAt(LocalDateTime.now().minusDays(w));
                    workoutLogRepository.save(wl);
                }
            } else if (i % 3 == 0) {
                dailyTaskCompletionRepository.save(new DailyTaskCompletion(
                        u, LocalDate.now(), "WORKOUT", "Circuit", 20, null));
            }
        }
        entityManager.flush();
        entityManager.clear();
        return users;
    }

    private void measureScope(String label, String username, String scope) {
        SessionFactory sf = entityManagerFactory.unwrap(SessionFactory.class);
        Statistics stats = sf.getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        long t0 = System.nanoTime();
        LeaderboardResponseDto resp = leaderboardService.getLeaderboard(username, scope);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        long queries = stats.getPrepareStatementCount();

        System.out.printf("[PERF][%s][scope=%s] queries=%d elapsedMs=%d entries=%d%n",
                label, scope, queries, elapsedMs, resp.getEntries().size());
    }

    @Test
    @DisplayName("Measure leaderboard SQL query count and correctness for 10 and 50 users")
    void testLeaderboardQueryCountsAndCorrectness() {
        List<User> users10 = seedUsers(10, "p10");
        User target10 = users10.get(0); // Maharashtra, Pune, 120 pts, 1 challenge, 1 workout
        User tieWinner10 = users10.get(1); // Karnataka, Central, 120 pts, 1 challenge, 2 workouts

        measureScope("10_USERS", target10.getUsername(), "global");
        measureScope("10_USERS", target10.getUsername(), "state");
        measureScope("10_USERS", target10.getUsername(), "district");

        // Verify correctness, tie-breaking, and scopes
        LeaderboardResponseDto global10 = leaderboardService.getLeaderboard(target10.getUsername(), "global");
        assertTrue(global10.getEntries().size() >= 10);
        LeaderboardEntryDto first = global10.getEntries().get(0);
        LeaderboardEntryDto second = global10.getEntries().get(1);
        assertEquals(tieWinner10.getUsername(), first.getUsername(), "User with more workouts wins tie-break");
        assertEquals(target10.getUsername(), second.getUsername());
        assertEquals(1, first.getRank());
        assertEquals(2, second.getRank());
        assertNotNull(global10.getCurrentUserEntry());
        assertEquals(2, global10.getCurrentUserEntry().getRank());

        LeaderboardResponseDto state10 = leaderboardService.getLeaderboard(target10.getUsername(), "state");
        assertTrue(state10.getEntries().stream().allMatch(e -> "Maharashtra".equals(e.getState())));

        LeaderboardResponseDto district10 = leaderboardService.getLeaderboard(target10.getUsername(), "district");
        assertTrue(district10.getEntries().stream()
                .allMatch(e -> "Pune".equals(e.getDistrict()) && "Maharashtra".equals(e.getState())));

        entityManager.clear();
        List<User> users50 = seedUsers(50, "p50");
        User target50 = users50.get(0);
        measureScope("50_USERS", target50.getUsername(), "global");
        measureScope("50_USERS", target50.getUsername(), "state");
        measureScope("50_USERS", target50.getUsername(), "district");
    }
}
