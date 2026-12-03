package com.team.student.authentication;

import jakarta.validation.constraints.Size;

public record GuestSessionRequest(
    @Size(max = 30, message = "Nickname cannot exceed 30 characters")
    String nickname
) {
}
