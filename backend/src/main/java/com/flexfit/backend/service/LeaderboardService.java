package com.flexfit.backend.service;

import com.flexfit.backend.dto.response.LeaderboardEntryDto;
import com.flexfit.backend.dto.response.LeaderboardResponseDto;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class LeaderboardService {

    private final UserRepository userRepository;
    private final FitnessProfileRepository fitnessProfileRepository;
    private final UserChallengeRepository userChallengeRepository;
    private final WorkoutLogRepository workoutLogRepository;
    private final ChallengeService challengeService;
    private final DailyTaskCompletionRepository dailyTaskCompletionRepository;

    public LeaderboardService(UserRepository userRepository,
                              FitnessProfileRepository fitnessProfileRepository,
                              UserChallengeRepository userChallengeRepository,
                              WorkoutLogRepository workoutLogRepository,
                              ChallengeService challengeService) {
        this(userRepository, fitnessProfileRepository, userChallengeRepository, workoutLogRepository, challengeService, null);
    }

    @Autowired
    public LeaderboardService(UserRepository userRepository,
                              FitnessProfileRepository fitnessProfileRepository,
                              UserChallengeRepository userChallengeRepository,
                              WorkoutLogRepository workoutLogRepository,
                              ChallengeService challengeService,
                              DailyTaskCompletionRepository dailyTaskCompletionRepository) {
        this.userRepository = userRepository;
        this.fitnessProfileRepository = fitnessProfileRepository;
        this.userChallengeRepository = userChallengeRepository;
        this.workoutLogRepository = workoutLogRepository;
        this.challengeService = challengeService;
        this.dailyTaskCompletionRepository = dailyTaskCompletionRepository;
    }

    @Transactional
    public LeaderboardResponseDto getLeaderboard(String username, String scopeParam) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));

        challengeService.syncProgressForUser(currentUser.getId());

        String scope = normalizeScope(scopeParam);
        FitnessProfile currentProfile = fitnessProfileRepository.findByUserId(currentUser.getId()).orElse(null);

        String targetState = currentProfile != null && currentProfile.getState() != null
                ? currentProfile.getState().trim()
                : "";
        String targetDistrict = currentProfile != null && currentProfile.getDistrict() != null
                ? currentProfile.getDistrict().trim()
                : "";

        String filterLabel = switch (scope) {
            case "state" -> targetState.isEmpty() ? "State (Not Set)" : targetState;
            case "district" -> targetDistrict.isEmpty() ? "District (Not Set)" : targetDistrict + (targetState.isEmpty() ? "" : ", " + targetState);
            default -> "Global";
        };

        List<Object[]> userRows = switch (scope) {
            case "state" -> targetState.isEmpty()
                    ? List.of()
                    : userRepository.findActiveLeaderboardUsersByState(targetState);
            case "district" -> targetDistrict.isEmpty()
                    ? List.of()
                    : userRepository.findActiveLeaderboardUsersByDistrict(targetDistrict, targetState);
            default -> userRepository.findActiveLeaderboardUsersGlobal();
        };

        List<LeaderboardEntryDto> entries = new ArrayList<>(userRows.size());
        if (!userRows.isEmpty()) {
            List<Long> userIds = new ArrayList<>(userRows.size());
            for (Object[] row : userRows) {
                userIds.add(((Number) row[0]).longValue());
            }

            Map<Long, long[]> challengeStatsByUserId = new HashMap<>();
            List<Object[]> challengeRows = userChallengeRepository.findCompletedChallengeStatsByUserIds(userIds);
            if (challengeRows != null) {
                for (Object[] row : challengeRows) {
                    Long uid = ((Number) row[0]).longValue();
                    long completedCount = ((Number) row[1]).longValue();
                    long points = ((Number) row[2]).longValue();
                    challengeStatsByUserId.put(uid, new long[]{completedCount, points});
                }
            }

            Map<Long, Long> taskPointsByUserId = new HashMap<>();
            if (dailyTaskCompletionRepository != null) {
                List<Object[]> taskRows = dailyTaskCompletionRepository.sumPointsByUserIds(userIds);
                if (taskRows != null) {
                    for (Object[] row : taskRows) {
                        taskPointsByUserId.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                    }
                }
            }

            Map<Long, Long> workoutCountsByUserId = new HashMap<>();
            List<Object[]> workoutRows = workoutLogRepository.countWorkoutsByUserIds(userIds);
            if (workoutRows != null) {
                for (Object[] row : workoutRows) {
                    workoutCountsByUserId.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                }
            }

            for (Object[] row : userRows) {
                Long uid = ((Number) row[0]).longValue();
                String uname = (String) row[1];
                String displayName = (String) row[2];
                String state = (String) row[3];
                String district = (String) row[4];

                long[] challengeStats = challengeStatsByUserId.get(uid);
                long completedChallenges = challengeStats != null ? challengeStats[0] : 0L;
                long challengePoints = challengeStats != null ? challengeStats[1] : 0L;
                long taskPoints = taskPointsByUserId.getOrDefault(uid, 0L);
                long points = challengePoints + taskPoints;
                long completedWorkouts = workoutCountsByUserId.getOrDefault(uid, 0L);

                LeaderboardEntryDto entry = new LeaderboardEntryDto();
                entry.setUserId(uid);
                entry.setUsername(uname);
                entry.setDisplayName(displayName);
                entry.setState(state);
                entry.setDistrict(district);
                entry.setTotalPoints(points);
                entry.setCompletedChallenges(completedChallenges);
                entry.setCompletedWorkouts(completedWorkouts);
                entry.setCurrentUser(uid.equals(currentUser.getId()));
                entries.add(entry);
            }
        }

        entries.sort(Comparator
                .comparingLong(LeaderboardEntryDto::getTotalPoints).reversed()
                .thenComparing(Comparator.comparingLong(LeaderboardEntryDto::getCompletedChallenges).reversed())
                .thenComparing(Comparator.comparingLong(LeaderboardEntryDto::getCompletedWorkouts).reversed())
                .thenComparing(LeaderboardEntryDto::getUsername, String.CASE_INSENSITIVE_ORDER));

        LeaderboardEntryDto currentUserEntry = null;
        for (int i = 0; i < entries.size(); i++) {
            LeaderboardEntryDto e = entries.get(i);
            e.setRank(i + 1);
            if (e.isCurrentUser()) {
                currentUserEntry = e;
            }
        }

        LeaderboardResponseDto response = new LeaderboardResponseDto();
        response.setScope(scope);
        response.setFilterLabel(filterLabel);
        response.setCurrentUserEntry(currentUserEntry);
        response.setEntries(entries);
        return response;
    }

    private String normalizeScope(String scopeParam) {
        if (scopeParam == null) {
            return "global";
        }
        String lower = scopeParam.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("state") || lower.equals("district")) {
            return lower;
        }
        return "global";
    }
}
