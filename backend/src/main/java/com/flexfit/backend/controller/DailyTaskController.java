package com.flexfit.backend.controller;

import com.flexfit.backend.dto.response.ApiResponse;
import com.flexfit.backend.dto.response.TodayTasksSummaryDto;
import com.flexfit.backend.service.DailyTaskService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/daily-tasks")
public class DailyTaskController {

    private final DailyTaskService dailyTaskService;

    public DailyTaskController(DailyTaskService dailyTaskService) {
        this.dailyTaskService = dailyTaskService;
    }

    @GetMapping("/today")
    public ResponseEntity<ApiResponse<TodayTasksSummaryDto>> getTodayTasks(
            @AuthenticationPrincipal UserDetails userDetails) {
        TodayTasksSummaryDto summary = dailyTaskService.getTodayTasksSummary(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success("Today's tasks retrieved", summary));
    }
}
