package roadmap_ai.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;
import roadmap_ai.filter.UserAuthFilter;
import roadmap_ai.model.User;
import roadmap_ai.repository.UserRepository;

import java.util.*;

/**
 * Mirrors backend/routes/github.js
 */
@RestController
@RequestMapping("/api/v1/fetchGithub")
public class GithubController {

    private final UserRepository userRepository;
    private final RestTemplate restTemplate;

    public GithubController(UserRepository userRepository, RestTemplate restTemplate) {
        this.userRepository = userRepository;
        this.restTemplate = restTemplate;
    }

    // githubRouter.post("/username", ...)
    @PostMapping("/username")
    public ResponseEntity<Map<String, Object>> username(@RequestBody Map<String, Object> body,
                                                          HttpServletRequest request) {
        String githubHandle = body.get("githubHandle") == null ? null : String.valueOf(body.get("githubHandle"));
        String userId = (String) request.getAttribute(UserAuthFilter.USER_ID_ATTRIBUTE);

        // Note: original code calls res.json() here WITHOUT return, so execution continues
        // (a pre-existing quirk in the JS) - preserved by simply not returning either.
        if (githubHandle == null) {
            // mirrors res.json({ status: 400, message: "Github username is required" }) without return
        }

        try {
            String url = "https://api.github.com/users/" + githubHandle + "/repos?sort=updated&per_page=10";
            JsonNode repos = restTemplate.getForObject(url, JsonNode.class);

            Set<String> skillsSet = new LinkedHashSet<>();
            if (repos != null && repos.isArray()) {
                for (JsonNode repo : repos) {
                    JsonNode language = repo.get("language");
                    if (language != null && !language.isNull()) {
                        skillsSet.add(language.asText());
                    }
                }
            }

            List<String> detectedSkills = new ArrayList<>(skillsSet);

            Optional<User> found = userRepository.findById(userId);
            User updatedUser = null;
            if (found.isPresent()) {
                User user = found.get();
                user.setGithubUsername(githubHandle);
                user.setGithubSkills(detectedSkills);
                updatedUser = userRepository.save(user);
            }

            Map<String, Object> res = new HashMap<>();
            res.put("status", 200);
            res.put("message", "GitHub Synced");
            res.put("skills", detectedSkills);
            res.put("user", updatedUser);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 500);
            res.put("error", "Server error");
            return ResponseEntity.ok(res);
        }
    }
}
