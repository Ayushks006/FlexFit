package com.flexfit.backend.repository;

import com.flexfit.backend.entity.DailyTaskCompletion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface DailyTaskCompletionRepository extends JpaRepository<DailyTaskCompletion, Long> {

    List<DailyTaskCompletion> findByUserIdAndTaskDate(Long userId, LocalDate taskDate);

    List<DailyTaskCompletion> findByUserIdAndTaskDateBetween(Long userId, LocalDate startDate, LocalDate endDate);

    Optional<DailyTaskCompletion> findByUserIdAndTaskDateAndTaskType(Long userId, LocalDate taskDate, String taskType);

    boolean existsByUserIdAndTaskDateAndTaskType(Long userId, LocalDate taskDate, String taskType);

    List<DailyTaskCompletion> findByUserIdAndTaskTypeAndReferenceId(Long userId, String taskType, Long referenceId);

    List<DailyTaskCompletion> findByUserIdAndTaskTypeNotAndReferenceId(Long userId, String taskType, Long referenceId);

    @Query("SELECT COALESCE(SUM(d.pointsAwarded), 0) FROM DailyTaskCompletion d WHERE d.user.id = :userId")
    long sumPointsByUserId(@Param("userId") Long userId);

    @Query("SELECT COALESCE(SUM(d.pointsAwarded), 0) FROM DailyTaskCompletion d WHERE d.user.id = :userId AND d.taskDate = :taskDate")
    long sumPointsByUserIdAndTaskDate(@Param("userId") Long userId, @Param("taskDate") LocalDate taskDate);

    @Query("SELECT d.user.id, COALESCE(SUM(d.pointsAwarded), 0) " +
           "FROM DailyTaskCompletion d " +
           "WHERE d.user.id IN :userIds " +
           "GROUP BY d.user.id")
    List<Object[]> sumPointsByUserIds(@Param("userIds") Collection<Long> userIds);
}
