package com.team.student.authentication;

import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class RacerUserDetailsService implements UserDetailsService {

    private final RacerRepository racerRepository;

    public RacerUserDetailsService(RacerRepository racerRepository) {
        this.racerRepository = racerRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        Racer racer = racerRepository.findByUsernameIgnoreCase(username == null ? "" : username.trim())
            .orElseThrow(() -> new UsernameNotFoundException("Racer not found: " + username));
        return new RacerUserDetails(racer);
    }
}
