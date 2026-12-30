package com.dawnrise.school.voice;

import com.dawnrise.school.operations.common.OperationsActor;
import com.dawnrise.school.voice.VoiceModels.Answer;
import com.dawnrise.school.voice.VoiceModels.Question;
import com.dawnrise.school.voice.VoiceModels.Sentence;
import com.dawnrise.school.voice.VoiceModels.Settings;
import com.dawnrise.school.voice.VoiceModels.Step;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The hands-free voice mode, for everyone who signs in to a school. */
@RestController
@RequestMapping("/api/v1/voice")
@PreAuthorize("@schoolTenantSecurity.hasOrganization(authentication)")
public class VoiceController {
    private final VoiceService service;
    private final VoiceProperties properties;

    public VoiceController(VoiceService service, VoiceProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping("/settings")
    public Settings settings() {
        return new Settings(properties.hasModel(), properties.hasAnswers(), properties.getOnlineSpeech());
    }

    /** 204 when the model cannot answer now. */
    @PostMapping("/understand")
    public ResponseEntity<Step> understand(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Sentence sentence) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return service.understand(OperationsActor.from(jwt).userId(), roles == null ? List.of() : roles, sentence)
                .map(step -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(step))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** A general knowledge question. 204 when it cannot be answered now or the platform has switched this off. */
    @PostMapping("/answer")
    public ResponseEntity<Answer> answer(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Question question) {
        return service.answer(OperationsActor.from(jwt).userId(), question)
                .map(answer -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(answer))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @ExceptionHandler(VoiceService.TooManySentencesException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    void tooMany() {
    }
}
