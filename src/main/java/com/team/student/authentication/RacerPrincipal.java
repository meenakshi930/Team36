package com.team.student.authentication;

import java.security.Principal;

/** Server-derived authenticated identity for HTTP sessions and WebSocket/STOMP principals. */
public record RacerPrincipal(Long racerId, String username, String displayName, String role) implements Principal {

    public RacerPrincipal(String username, String role) {
        this(null, username, username, role);
    }

    public static RacerPrincipal guest(String username) {
        return new RacerPrincipal(null, username, username, "GUEST");
    }

    @Override
    public String getName() {
        return username;
    }
}
