package com.team.student.authentication;

public record AuthUserResponse(
    boolean authenticated,
    Long racerId,
    String username,
    String displayName,
    String role,
    boolean guest
) {
    public static AuthUserResponse anonymous() {
        return new AuthUserResponse(false, null, null, null, null, false);
    }

    public static AuthUserResponse from(RacerUserDetails details) {
        return new AuthUserResponse(
            true,
            details.getRacerId(),
            details.getUsername(),
            details.getDisplayName(),
            details.getRole().name(),
            details.isGuest()
        );
    }
}
