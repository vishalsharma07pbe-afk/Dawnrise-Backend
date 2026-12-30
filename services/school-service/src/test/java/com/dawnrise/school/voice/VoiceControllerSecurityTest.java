package com.dawnrise.school.voice;

import com.dawnrise.school.config.SecurityConfig;
import com.dawnrise.school.school.exception.GlobalExceptionHandler;
import com.dawnrise.school.security.SchoolTenantSecurity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(VoiceController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, SchoolTenantSecurity.class})
@TestPropertySource(properties = {"security.internal.api-key=test-internal-key",
        "security.internal.allowed-service-names[0]=academic-service"})
class VoiceControllerSecurityTest {
    private static final String BODY = """
            {"said":"open fees","guesses":[],"page":"Dashboard","items":[{"kind":"PAGE","name":"Fees"}],"before":[]}""";

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private JwtDecoder jwtDecoder;
    @MockitoBean
    private VoiceService service;

    private static RequestPostProcessor student() {
        return jwt().jwt(token -> token.subject("12").claim("organizationId", 9001).claim("roles", List.of("STUDENT")));
    }

    @Test
    void needsASchoolSignIn() throws Exception {
        mvc.perform(get("/api/v1/voice/settings")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/voice/understand").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/voice/answer").contentType(MediaType.APPLICATION_JSON).content("{\"said\":\"longest river\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/voice/settings").with(jwt().jwt(token -> token.subject("1"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void takesTheRoleFromTheTokenOnly() throws Exception {
        when(service.understand(eq(12L), eq(List.of("STUDENT")), any()))
                .thenReturn(Optional.of(new VoiceModels.Step(VoiceModels.Act.OPEN, VoiceModels.Kind.PAGE, "Fees", "")));
        mvc.perform(post("/api/v1/voice/understand").with(student()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk()).andExpect(jsonPath("$.act").value("OPEN")).andExpect(jsonPath("$.name").value("Fees"));
        verify(service).understand(eq(12L), eq(List.of("STUDENT")), any());
    }

    @Test
    void answersWithoutContentWhenTheModelIsAway() throws Exception {
        when(service.understand(eq(12L), any(), any())).thenReturn(Optional.empty());
        mvc.perform(post("/api/v1/voice/understand").with(student()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/voice/settings").with(student())).andExpect(status().isOk())
                .andExpect(jsonPath("$.understands").value(false)).andExpect(jsonPath("$.onlineSpeech").value("TAP"));
    }

    @Test
    void refusesOversizedSentences() throws Exception {
        mvc.perform(post("/api/v1/voice/understand").with(student()).contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("open fees", "a".repeat(201)))).andExpect(status().isBadRequest());
    }
}
