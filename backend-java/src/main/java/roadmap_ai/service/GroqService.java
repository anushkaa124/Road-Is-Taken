package roadmap_ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

/**
 * Mirrors the Groq SDK usage duplicated identically across
 * routes/roadmap.js, routes/resume.js, routes/oss.js:
 *
 *   const groq = new Groq({ apiKey: process.env.GROQ_API_KEY });
 *   const retryWithBackoff = async (fn, retries = 3, delay = 1000) => { ... }
 *   groq.chat.completions.create({ messages: [...], model: "openai/gpt-oss-120b" })
 */
@Service
public class GroqService {

    private static final String MODEL = "openai/gpt-oss-120b";
    private static final String GROQ_URL = "https://api.groq.com/openai/v1/chat/completions";

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiKey;

    public GroqService(RestTemplate restTemplate, ObjectMapper objectMapper,
                        @Value("${groq.api.key}") String apiKey) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
    }

    /**
     * Mirrors: groq.chat.completions.create({ messages: [{role:"user", content: prompt}], model })
     * Returns choices[0].message.content (or "" if missing), same as `phase1Text`/`phase2Text` in the original.
     */
    private String chatCompletion(String prompt) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(apiKey);

        Map<String, Object> body = Map.of(
                "messages", List.of(Map.of("role", "user", "content", prompt)),
                "model", MODEL
        );

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);
        JsonNode response = restTemplate.postForObject(GROQ_URL, entity, JsonNode.class);

        if (response == null) return "";
        JsonNode choices = response.get("choices");
        if (choices == null || !choices.isArray() || choices.isEmpty()) return "";
        JsonNode message = choices.get(0).get("message");
        if (message == null) return "";
        JsonNode content = message.get("content");
        return content == null ? "" : content.asText("");
    }

    /**
     * Mirrors the `retryWithBackoff` helper: retries up to `retries` times (default 3),
     * doubling `delay` (default starts at 1000ms) each time, but ONLY on a 503 status,
     * and only retries while i < retries - 1 (i.e. does not sleep after the final attempt).
     */
    public String chatCompletionWithRetry(String prompt) {
        int retries = 3;
        long delay = 1000;

        for (int i = 0; i < retries; i++) {
            try {
                return chatCompletion(prompt);
            } catch (HttpStatusCodeException e) {
                boolean is503 = e.getStatusCode().value() == 503;
                if (is503 && i < retries - 1) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                    delay *= 2;
                } else {
                    throw e;
                }
            }
        }
        // Unreachable in practice (mirrors the JS function implicitly returning undefined
        // if the loop exits without returning/throwing, which cannot happen here either).
        return null;
    }

    /** Mirrors: phase1Text.replace(/```json|```/g, "").trim(); JSON.parse(...) */
    public JsonNode parseJsonResponse(String rawText) throws Exception {
        String cleaned = rawText.replaceAll("```json|```", "").trim();
        return objectMapper.readTree(cleaned);
    }
}
