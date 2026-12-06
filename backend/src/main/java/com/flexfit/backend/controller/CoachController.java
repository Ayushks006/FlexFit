package com.flexfit.backend.controller;

import com.flexfit.backend.dto.response.ApiResponse;
import com.flexfit.backend.dto.response.BonusTaskDto;
import com.flexfit.backend.dto.response.CoachOverviewDto;
import com.flexfit.backend.service.CoachService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/coach")
public class CoachController {

    private final CoachService coachService;

    public CoachController(CoachService coachService) {
        this.coachService = coachService;
    }

    @GetMapping("/today")
    public ResponseEntity<ApiResponse<CoachOverviewDto>> getTodayCoachOverview(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        CoachOverviewDto overview = coachService.getDailyCoachOverview(userDetails.getUsername(), date);
        return ResponseEntity.ok(ApiResponse.success("Daily coach overview retrieved", overview));
    }

    @PostMapping("/bonus-tasks/{id}/complete")
    public ResponseEntity<ApiResponse<BonusTaskDto>> completeBonusTask(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable("id") Long id) {
        BonusTaskDto completed = coachService.completeBonusTask(userDetails.getUsername(), id);
        return ResponseEntity.ok(ApiResponse.success("Bonus task completed (0 points awarded)", completed));
    }
}
