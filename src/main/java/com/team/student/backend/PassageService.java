package com.team.student.backend;

import com.team.student.database.DifficultyLevel;
import com.team.student.database.Passage;
import com.team.student.database.PassageMode;
import com.team.student.database.PassageRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class PassageService {

    private final PassageRepository passageRepository;

    public PassageService(PassageRepository passageRepository) {
        this.passageRepository = passageRepository;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listPublicMetadata(PassageMode mode) {
        List<Passage> list = mode == null
            ? passageRepository.findByActiveTrueOrderByModeAscTitleAsc()
            : passageRepository.findByModeAndActiveTrue(mode);
        return list.stream().map(this::toMetadataDto).toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAllForAdmin() {
        return passageRepository.findAllByOrderByModeAscTitleAsc().stream()
            .map(this::toAdminDto)
            .toList();
    }

    @Transactional
    public Map<String, Object> createPassage(PassageRequest request) {
        String title = request.title().trim();
        String text = normalizeText(request.text());
        validatePassageContent(title, text);
        Passage passage = passageRepository.save(new Passage(
            title,
            text,
            request.mode(),
            request.difficulty(),
            request.active() == null || request.active()
        ));
        return toAdminDto(passage);
    }

    @Transactional
    public Map<String, Object> updatePassage(Long id, PassageRequest request) {
        Passage passage = passageRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Passage not found"));
        String title = request.title().trim();
        String text = normalizeText(request.text());
        validatePassageContent(title, text);
        passage.setTitle(title);
        passage.setText(text);
        passage.setMode(request.mode());
        if (request.difficulty() != null) {
            passage.setDifficulty(request.difficulty());
        }
        if (request.active() != null) {
            passage.setActive(request.active());
        }
        return toAdminDto(passageRepository.save(passage));
    }

    @Transactional
    public Map<String, Object> setPassageActive(Long id, boolean active) {
        Passage passage = passageRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Passage not found"));
        if (!active && passageRepository.countByActiveTrue() <= 1 && passage.isActive()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "At least one active passage must remain");
        }
        passage.setActive(active);
        return toAdminDto(passageRepository.save(passage));
    }

    private void validatePassageContent(String title, String text) {
        if (title.length() < 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Passage title must be at least 3 characters");
        }
        if (text.length() < 20 || text.length() > 3500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Passage content must be between 20 and 3500 characters");
        }
    }

    private String normalizeText(String raw) {
        return raw == null ? "" : raw.trim().replace("\r\n", "\n").replace('\n', ' ').replaceAll("\\s{2,}", " ");
    }

    private Map<String, Object> toMetadataDto(Passage p) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", p.getId());
        map.put("title", p.getTitle());
        map.put("mode", p.getMode().name());
        map.put("difficulty", p.getDifficulty().name());
        map.put("length", p.getLength());
        map.put("active", p.isActive());
        return map;
    }

    private Map<String, Object> toAdminDto(Passage p) {
        Map<String, Object> map = toMetadataDto(p);
        map.put("text", p.getText());
        map.put("createdAt", p.getCreatedAt() != null ? p.getCreatedAt().toString() : null);
        map.put("updatedAt", p.getUpdatedAt() != null ? p.getUpdatedAt().toString() : null);
        return map;
    }

    public record PassageRequest(
        @NotBlank(message = "Title is required")
        @Size(min = 3, max = 150)
        String title,

        @NotBlank(message = "Passage text is required")
        @Size(min = 20, max = 3500)
        String text,

        @NotNull(message = "Passage mode is required")
        PassageMode mode,

        DifficultyLevel difficulty,
        Boolean active
    ) {
    }
}
