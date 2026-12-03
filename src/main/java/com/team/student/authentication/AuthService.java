package com.team.student.authentication;

import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import com.team.student.database.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.security.SecureRandom;
import java.util.Locale;

@Service
public class AuthService {

    private static final String GUEST_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final SecureRandom random = new SecureRandom();

    private final RacerRepository racerRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;

    public AuthService(RacerRepository racerRepository,
                       PasswordEncoder passwordEncoder,
                       AuthenticationManager authenticationManager,
                       SecurityContextRepository securityContextRepository) {
        this.racerRepository = racerRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
    }

    @Transactional
    public AuthUserResponse register(RegisterRequest request,
                                     HttpServletRequest httpRequest,
                                     HttpServletResponse httpResponse) {
        String normalizedUsername = request.username().trim().toLowerCase(Locale.ROOT);
        if (normalizedUsername.startsWith("guest_")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Username prefix 'guest_' is reserved");
        }
        if (racerRepository.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username is already taken");
        }
        String displayName = (request.displayName() == null || request.displayName().isBlank())
            ? request.username().trim()
            : request.displayName().trim();

        String hash = passwordEncoder.encode(request.password());
        Racer racer = racerRepository.save(new Racer(normalizedUsername, displayName, hash, Role.RACER, false));
        RacerUserDetails userDetails = new RacerUserDetails(racer);
        authenticateInSession(userDetails, httpRequest, httpResponse);
        return AuthUserResponse.from(userDetails);
    }

    public AuthUserResponse login(LoginRequest request,
                                  HttpServletRequest httpRequest,
                                  HttpServletResponse httpResponse) {
        String username = request.username().trim();
        Racer existing = racerRepository.findByUsernameIgnoreCase(username).orElse(null);
        if (existing != null && existing.isGuest()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Guest accounts cannot login with a password");
        }

        try {
            Authentication auth = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(username, request.password())
            );
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(auth);
            SecurityContextHolder.setContext(context);
            securityContextRepository.saveContext(context, httpRequest, httpResponse);
            RacerUserDetails details = (RacerUserDetails) auth.getPrincipal();
            return AuthUserResponse.from(details);
        } catch (DisabledException ex) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is disabled");
        } catch (AuthenticationException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }
    }

    @Transactional
    public AuthUserResponse createGuestSession(GuestSessionRequest request,
                                               HttpServletRequest httpRequest,
                                               HttpServletResponse httpResponse) {
        String suffix;
        String username;
        do {
            suffix = randomCode(6);
            username = "guest_" + suffix.toLowerCase(Locale.ROOT);
        } while (racerRepository.existsByUsernameIgnoreCase(username));

        String rawNick = request != null && request.nickname() != null ? request.nickname().trim() : "";
        String displayName = rawNick.isEmpty() ? "Guest-" + suffix : rawNick;

        Racer guest = racerRepository.save(new Racer(username, displayName, null, Role.GUEST, true));
        RacerUserDetails userDetails = new RacerUserDetails(guest);
        authenticateInSession(userDetails, httpRequest, httpResponse);
        return AuthUserResponse.from(userDetails);
    }

    public void logout(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        new SecurityContextLogoutHandler().logout(httpRequest, httpResponse, auth);
    }

    public AuthUserResponse currentUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
            || authentication instanceof AnonymousAuthenticationToken) {
            return AuthUserResponse.anonymous();
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof RacerUserDetails details) {
            return AuthUserResponse.from(details);
        }
        return racerRepository.findByUsernameIgnoreCase(authentication.getName())
            .map(r -> AuthUserResponse.from(new RacerUserDetails(r)))
            .orElse(AuthUserResponse.anonymous());
    }

    public static String requireAuthenticatedUsername(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        if (principal instanceof Authentication auth && auth instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.getName();
    }

    private void authenticateInSession(RacerUserDetails userDetails,
                                       HttpServletRequest httpRequest,
                                       HttpServletResponse httpResponse) {
        UsernamePasswordAuthenticationToken token = new UsernamePasswordAuthenticationToken(
            userDetails, null, userDetails.getAuthorities()
        );
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(token);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);
    }

    private String randomCode(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(GUEST_ALPHABET.charAt(random.nextInt(GUEST_ALPHABET.length())));
        }
        return sb.toString();
    }
}
