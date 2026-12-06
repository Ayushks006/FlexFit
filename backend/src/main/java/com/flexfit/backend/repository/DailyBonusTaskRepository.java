package com.flexfit.backend.repository;

import com.flexfit.backend.entity.DailyBonusTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface DailyBonusTaskRepository extends JpaRepository<DailyBonusTask, Long> {

    List<DailyBonusTask> findByUserIdAndTaskDateOrderByIdAsc(Long userId, LocalDate taskDate);

    Optional<DailyBonusTask> findByIdAndUserId(Long id, Long userId);

    Optional<DailyBonusTask> findByUserIdAndTaskDateAndTaskKey(Long userId, LocalDate taskDate, String taskKey);
}
