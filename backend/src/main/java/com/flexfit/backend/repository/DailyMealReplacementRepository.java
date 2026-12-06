package com.flexfit.backend.repository;

import com.flexfit.backend.entity.DailyMealReplacement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface DailyMealReplacementRepository extends JpaRepository<DailyMealReplacement, Long> {

    List<DailyMealReplacement> findByUserIdAndReplacementDate(Long userId, LocalDate replacementDate);

    Optional<DailyMealReplacement> findByUserIdAndReplacementDateAndMealSlot(
            Long userId, LocalDate replacementDate, String mealSlot);
}
