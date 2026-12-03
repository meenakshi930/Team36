package com.team.student.authentication;

import com.team.student.database.Racer;
import com.team.student.database.Role;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

public class RacerUserDetails implements UserDetails {

    private final Long racerId;
    private final String username;
    private final String displayName;
    private final String passwordHash;
    private final Role role;
    private final boolean guest;
    private final boolean enabled;

    public RacerUserDetails(Racer racer) {
        this.racerId = racer.getId();
        this.username = racer.getUsername();
        this.displayName = racer.getDisplayName();
        this.passwordHash = racer.getPasswordHash() == null ? "" : racer.getPasswordHash();
        this.role = racer.getRole();
        this.guest = racer.isGuest();
        this.enabled = racer.isEnabled();
    }

    public Long getRacerId() { return racerId; }
    public String getDisplayName() { return displayName; }
    public Role getRole() { return role; }
    public boolean isGuest() { return guest; }

    public RacerPrincipal toPrincipal() {
        return new RacerPrincipal(racerId, username, displayName, role.name());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return enabled;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }
}
