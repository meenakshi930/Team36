package com.team.student.frontend;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {

    @GetMapping({"/", "/login", "/register", "/leaderboard", "/profile", "/admin"})
    public String home() {
        return "index";
    }
}
