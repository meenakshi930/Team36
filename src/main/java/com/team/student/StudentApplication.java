package com.team.student;

import com.team.student.backend.TypingRaceProperties;
import com.team.student.database.DifficultyLevel;
import com.team.student.database.Passage;
import com.team.student.database.PassageMode;
import com.team.student.database.PassageRepository;
import com.team.student.database.Racer;
import com.team.student.database.RacerRepository;
import com.team.student.database.Role;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

@SpringBootApplication
@EnableConfigurationProperties(TypingRaceProperties.class)
public class StudentApplication {

    public static void main(String[] args) {
        SpringApplication.run(StudentApplication.class, args);
    }

    @Bean
    CommandLineRunner seedData(PassageRepository passages,
                               RacerRepository racers,
                               PasswordEncoder passwordEncoder,
                               TypingRaceProperties properties) {
        return args -> {
            seedPassages(passages);
            seedAdmin(racers, passwordEncoder, properties);
        };
    }

    private void seedPassages(PassageRepository passages) {
        List<Passage> catalog = List.of(
            // GENERAL
            new Passage("The Quiet Launch",
                "A good race begins with a clear signal and a steady rhythm across every line.",
                PassageMode.GENERAL, DifficultyLevel.MEDIUM, true),
            new Passage("Morning Momentum",
                "Focused hands move across the keyboard with calm precision when your eyes read one word ahead.",
                PassageMode.GENERAL, DifficultyLevel.MEDIUM, true),
            new Passage("City Signals",
                "Traffic lights flicker in the evening rain while commuters hurry toward the central station.",
                PassageMode.GENERAL, DifficultyLevel.MEDIUM, true),

            // EASY
            new Passage("Simple Steps",
                "Keep your wrists relaxed and tap each key softly to build smooth typing habits.",
                PassageMode.EASY, DifficultyLevel.EASY, true),
            new Passage("Sunny Trail",
                "A cool breeze blows over the green hills as birds sing near the quiet lake.",
                PassageMode.EASY, DifficultyLevel.EASY, true),
            new Passage("Fresh Start",
                "Small daily wins add up fast when you stay patient and keep your focus clear.",
                PassageMode.EASY, DifficultyLevel.EASY, true),

            // MEDIUM
            new Passage("Mountain Observatory",
                "High above the timberline, astronomers calibrate optical mirrors before twilight fades into deep starlight.",
                PassageMode.MEDIUM, DifficultyLevel.MEDIUM, true),
            new Passage("Harbor Blueprints",
                "Engineers reviewed tide charts, crane schedules, and cargo manifests before approving the new pier design.",
                PassageMode.MEDIUM, DifficultyLevel.MEDIUM, true),
            new Passage("Library Archive",
                "Digitizing centuries of handwritten ledgers requires careful indexing, steady lighting, and patient verification.",
                PassageMode.MEDIUM, DifficultyLevel.MEDIUM, true),

            // HARD
            new Passage("Quantum Cryptography",
                "Entangled photon pairs expose eavesdroppers immediately, forcing adversarial receivers to alter measurable quantum states.",
                PassageMode.HARD, DifficultyLevel.HARD, true),
            new Passage("Distributed Consensus",
                "Byzantine fault-tolerant protocols reconcile conflicting replicas despite asymmetric latency, packet reordering, and sudden node partitions.",
                PassageMode.HARD, DifficultyLevel.HARD, true),
            new Passage("Atmospheric Dynamics",
                "Baroclinic instability amplifies mid-latitude cyclones whenever steep thermal gradients intersect upper-tropospheric jet streaks.",
                PassageMode.HARD, DifficultyLevel.HARD, true),

            // TECHNICAL
            new Passage("Java Foundations",
                "Small methods, clear names, and useful tests make software easier to change and safer to deploy.",
                PassageMode.TECHNICAL, DifficultyLevel.HARD, true),
            new Passage("Server Authority",
                "Never trust client-reported timers or scores; validate sequence numbers, offsets, and elapsed durations on the server.",
                PassageMode.TECHNICAL, DifficultyLevel.HARD, true),
            new Passage("Socket Heartbeats",
                "WebSocket brokers maintain persistent bidirectional channels while heartbeat frames detect dropped peers before timeouts expire.",
                PassageMode.TECHNICAL, DifficultyLevel.HARD, true),

            // PROGRAMMING
            new Passage("Spring Endpoint",
                "public ResponseEntity<RoomDto> join(@PathVariable String code, Principal user) { return ResponseEntity.ok(service.join(code, user.getName())); }",
                PassageMode.PROGRAMMING, DifficultyLevel.HARD, true),
            new Passage("Stream Pipeline",
                "List<String> top = results.stream().filter(r -> !r.isFlagged()).sorted(byWpm).limit(20).map(RaceResult::getUsername).toList();",
                PassageMode.PROGRAMMING, DifficultyLevel.HARD, true),
            new Passage("Thread Safe Guard",
                "synchronized (state) { if (offset == buffer.length() && seq == lastSeq + 1) { buffer.append(batch); lastSeq = seq; } }",
                PassageMode.PROGRAMMING, DifficultyLevel.HARD, true),

            // QUOTES
            new Passage("Measure Twice",
                "Simplicity is prerequisite for reliability, and clarity of thought always precedes clean implementation.",
                PassageMode.QUOTES, DifficultyLevel.MEDIUM, true),
            new Passage("Steady Craft",
                "We are what we repeatedly do; excellence, therefore, is not an act, but a disciplined habit.",
                PassageMode.QUOTES, DifficultyLevel.MEDIUM, true),
            new Passage("Curious Minds",
                "Science is a way of thinking much more than it is a body of static facts.",
                PassageMode.QUOTES, DifficultyLevel.MEDIUM, true),

            // PRACTICE
            new Passage("Short Sprint",
                "Practice a little every day and your accuracy will improve before your speed.",
                PassageMode.PRACTICE, DifficultyLevel.EASY, true),
            new Passage("Home Row Drill",
                "Type cleanly without glancing down, letting muscle memory guide every finger back to home row.",
                PassageMode.PRACTICE, DifficultyLevel.EASY, true),
            new Passage("Rhythm Check",
                "Consistent pacing beats frantic bursts because fewer mistakes mean fewer costly corrections.",
                PassageMode.PRACTICE, DifficultyLevel.EASY, true)
        );

        for (Passage candidate : catalog) {
            if (!passages.existsByTitleIgnoreCaseAndMode(candidate.getTitle(), candidate.getMode())) {
                passages.save(candidate);
            }
        }
    }

    private void seedAdmin(RacerRepository racers, PasswordEncoder encoder, TypingRaceProperties properties) {
        String adminUsername = properties.getAdmin().getUsername().trim().toLowerCase();
        if (!racers.existsByUsernameIgnoreCase(adminUsername)) {
            racers.save(new Racer(
                adminUsername,
                properties.getAdmin().getDisplayName(),
                encoder.encode(properties.getAdmin().getPassword()),
                Role.ADMIN,
                false
            ));
        }
    }
}
