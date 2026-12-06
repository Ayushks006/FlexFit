package com.flexfit.backend.controller.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Legacy /coach web route redirected to the integrated Workout & Challenge Generator on /workouts.
 */
@Controller
public class WebCoachController {

    @GetMapping("/coach")
    public String redirectCoachToWorkouts() {
        return "redirect:/workouts";
    }
}
