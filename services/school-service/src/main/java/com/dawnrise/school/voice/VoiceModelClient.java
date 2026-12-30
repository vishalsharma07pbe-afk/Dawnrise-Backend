package com.dawnrise.school.voice;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.net.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Talks to the platform's own Ollama server. */
@Component
public class VoiceModelClient {
    private final VoiceProperties properties;
    private final RestClient client;

    public VoiceModelClient(VoiceProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(2));
        requests.setReadTimeout(properties.getTimeout());
        // Straight to our own server, never through an outgoing proxy.
        requests.setProxy(Proxy.NO_PROXY);
        this.client = RestClient.builder().requestFactory(requests).build();
    }

    String ask(String system, String user, Map<String, Object> form, int words) {
        JsonNode answer = client.post().uri(properties.getModelUrl().trim().replaceAll("/+$", "") + "/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("model", properties.getModel(), "stream", false, "keep_alive", "30m", "format", form,
                        "options", Map.of("temperature", 0, "num_predict", words, "num_ctx", 4096),
                        "messages", List.of(Map.of("role", "system", "content", system),
                                Map.of("role", "user", "content", user))))
                .retrieve().body(JsonNode.class);
        return answer == null ? "" : answer.path("message").path("content").asString("");
    }
}
