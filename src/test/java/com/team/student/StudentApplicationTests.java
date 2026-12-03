package com.team.student;

import com.team.student.database.PassageMode;
import com.team.student.database.PassageRepository;
import com.team.student.database.RacerRepository;
import com.team.student.database.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class StudentApplicationTests {

    @Autowired
    private PassageRepository passageRepository;

    @Autowired
    private RacerRepository racerRepository;

    @Test
    void contextLoadsAndSeedsPassagesAndAdmin() {
        for (PassageMode mode : PassageMode.values()) {
            assertThat(passageRepository.findByModeAndActiveTrue(mode)).isNotEmpty();
        }
        assertThat(racerRepository.findByUsernameIgnoreCase("admin"))
            .isPresent()
            .get()
            .satisfies(admin -> assertThat(admin.getRole()).isEqualTo(Role.ADMIN));
    }
}
