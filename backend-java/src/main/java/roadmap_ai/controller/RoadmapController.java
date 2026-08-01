package roadmap_ai.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;
import roadmap_ai.filter.UserAuthFilter;
import roadmap_ai.model.Roadmap;
import roadmap_ai.model.User;
import roadmap_ai.repository.RoadmapRepository;
import roadmap_ai.repository.UserRepository;
import roadmap_ai.service.GroqService;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Mirrors backend/routes/roadmap.js
 */
@RestController
@RequestMapping("/api/v1/roadmap")
public class RoadmapController {

    private final RoadmapRepository roadmapRepository;
    private final UserRepository userRepository;
    private final GroqService groqService;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    private static final Pattern GITHUB_URL_REGEX = Pattern.compile("github\\.com/([^/]+)/([^/]+)");

    public RoadmapController(RoadmapRepository roadmapRepository, UserRepository userRepository,
                              GroqService groqService, RestTemplate restTemplate, ObjectMapper objectMapper) {
        this.roadmapRepository = roadmapRepository;
        this.userRepository = userRepository;
        this.groqService = groqService;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
    }

    // roadmapRouter.post("/generate", ...)
    @PostMapping("/generate")
    public ResponseEntity<Map<String, Object>> generate(@RequestBody Map<String, Object> body,
                                                          HttpServletRequest request) {
        try {
            String domain = body.get("domain") == null ? null : String.valueOf(body.get("domain"));
            String userId = (String) request.getAttribute(UserAuthFilter.USER_ID_ATTRIBUTE);

            Optional<User> foundUser = userRepository.findById(userId);
            if (foundUser.isEmpty()) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 404);
                res.put("message", "user not found");
                return ResponseEntity.ok(res);
            }
            User user = foundUser.get();

            // ============ PHASE 1: Generate Structure ============
            String skillsJoined = String.join(", ", user.getGithubSkills() == null ? List.of() : user.getGithubSkills());
            String phase1Prompt = """
                Act as a Senior Engineering Mentor. Create a learning roadmap STRUCTURE for: "%s".

                USER CONTEXT:
                - Verified Skills (Already knows these): [%s]

                REQUIREMENTS:
                1. Generate a Directed Acyclic Graph (DAG) of learning topics (10-15 nodes max).
                2. **SMART INPUT LOGIC**:
                   - If a topic matches "Verified Skills" or is a prerequisite, mark as "completed".
                   - If a topic is the immediate next step, set status to "pending". All others "locked".
                3. Return ONLY valid JSON. No markdown. No text.
                4. Keep this LIGHTWEIGHT - only labels and structure, details come later.

                JSON STRUCTURE:
                {
                    "nodes": [
                        { "id": "1", "label": "Topic Name", "status": "completed" | "pending" | "locked" }
                    ],
                    "edges": [
                        { "id": "e1-2", "source": "1", "target": "2" }
                    ]
                }
            """.formatted(domain, skillsJoined);

            String phase1Text = groqService.chatCompletionWithRetry(phase1Prompt);
            if (phase1Text == null) phase1Text = "";
            JsonNode structure = groqService.parseJsonResponse(phase1Text);

            // ============ PHASE 2: Enrich Nodes in Batches ============
            int batchSize = 5;
            Map<String, JsonNode> enrichedDetails = new LinkedHashMap<>();
            List<JsonNode> structureNodes = new ArrayList<>();
            structure.get("nodes").forEach(structureNodes::add);

            for (int i = 0; i < structureNodes.size(); i += batchSize) {
                List<JsonNode> batch = structureNodes.subList(i, Math.min(i + batchSize, structureNodes.size()));
                String batchLabels = batch.stream()
                        .map(n -> "- ID: " + n.get("id").asText() + ", Topic: " + n.get("label").asText())
                        .collect(Collectors.joining("\n"));

                String phase2Prompt = """
                    You are enriching roadmap nodes for the domain: "%s".

                    For each topic below, provide learning details.

                    TOPICS:
                    %s

                    Return ONLY valid JSON. No markdown.
                    Format:
                    {
                        "<id>": {
                            "description": "Brief 1-2 sentence explanation",
                            "estimatedTime": "e.g. 4 Hours, 2 Days",
                            "resources": [{ "title": "Resource Name", "url": "https://..." }],
                            "projectIdea": "A practical project to apply this"
                        }
                    }
                """.formatted(domain, batchLabels);

                String phase2Text = groqService.chatCompletionWithRetry(phase2Prompt);
                if (phase2Text == null) phase2Text = "";
                JsonNode batchDetails = groqService.parseJsonResponse(phase2Text);
                batchDetails.fields().forEachRemaining(entry -> enrichedDetails.put(entry.getKey(), entry.getValue()));
            }

            // ============ Merge Structure + Details ============
            List<Roadmap.RoadmapNode> nodesWithPos = new ArrayList<>();
            for (JsonNode node : structureNodes) {
                JsonNode details = enrichedDetails.getOrDefault(node.get("id").asText(), objectMapper.createObjectNode());

                Roadmap.RoadmapNode rn = new Roadmap.RoadmapNode();
                rn.setId(node.get("id").asText());
                rn.setType("topic");

                Roadmap.NodeData data = new Roadmap.NodeData();
                data.setLabel(node.get("label").asText());
                data.setDescription(textOrDefault(details, "description", ""));
                data.setEstimatedTime(textOrDefault(details, "estimatedTime", "TBD"));
                data.setResources(parseResources(details.get("resources")));
                data.setProjectIdea(textOrDefault(details, "projectIdea", ""));
                rn.setData(data);

                String status = node.hasNonNull("status") ? node.get("status").asText().toLowerCase() : "locked";
                rn.setStatus(status);

                Roadmap.Position pos = new Roadmap.Position();
                pos.setX(0.0);
                pos.setY(0.0);
                rn.setPosition(pos);

                nodesWithPos.add(rn);
            }

            List<Roadmap.RoadmapEdge> edges = new ArrayList<>();
            structure.get("edges").forEach(e -> {
                Roadmap.RoadmapEdge edge = new Roadmap.RoadmapEdge();
                edge.setId(textOrDefault(e, "id", null));
                edge.setSource(textOrDefault(e, "source", null));
                edge.setTarget(textOrDefault(e, "target", null));
                edges.add(edge);
            });

            Roadmap newRoadmap = new Roadmap();
            newRoadmap.setUser(userId);
            newRoadmap.setDomain(domain);
            newRoadmap.setNodes(nodesWithPos);
            newRoadmap.setEdges(edges);

            roadmapRepository.save(newRoadmap);

            Map<String, Object> res = new HashMap<>();
            res.put("status", 200);
            res.put("message", "Roadmap generated successfully");
            res.put("newRoadmap", newRoadmap);
            return ResponseEntity.ok(res);
        } catch (Exception error) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 500);
            res.put("message", "AI call failed, unable to generate roadmap");
            res.put("error", error.getMessage());
            return ResponseEntity.ok(res);
        }
    }

    // roadmapRouter.get("/view", ...)
    @GetMapping("/view")
    public ResponseEntity<Map<String, Object>> view(HttpServletRequest request) {
        try {
            String userId = (String) request.getAttribute(UserAuthFilter.USER_ID_ATTRIBUTE);
            Roadmap roadmap = roadmapRepository.findFirstByUserOrderByCreatedAtDesc(userId);

            if (roadmap == null) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 404);
                res.put("message", "Failed to fetch roadmap");
                return ResponseEntity.ok(res);
            }

            Map<String, Object> res = new HashMap<>();
            res.put("status", 200);
            res.put("message", "Roadmap fetched successfully");
            res.put("roadmap", roadmap);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 500);
            res.put("message", "Server error");
            return ResponseEntity.ok(res);
        }
    }

    // roadmapRouter.put("/update", ...)
    @PutMapping("/update")
    public ResponseEntity<Map<String, Object>> update(@RequestBody Map<String, Object> body) {
        try {
            String roadmapId = String.valueOf(body.get("roadmapId"));
            String nodeId = String.valueOf(body.get("nodeId"));
            String status = String.valueOf(body.get("status"));

            Optional<Roadmap> found = roadmapRepository.findById(roadmapId);
            if (found.isEmpty()) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 404);
                res.put("message", "Roadmap not found");
                return ResponseEntity.ok(res);
            }
            Roadmap roadmap = found.get();

            int nodeIndex = indexOfNode(roadmap, nodeId);
            if (nodeIndex == -1) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 404);
                res.put("message", "node not found");
                return ResponseEntity.ok(res);
            }

            roadmap.getNodes().get(nodeIndex).setStatus(status);

            if ("completed".equals(status)) {
                unlockOutgoingNodes(roadmap, nodeId);
            }

            roadmapRepository.save(roadmap);

            Map<String, Object> res = new HashMap<>();
            res.put("status", 200);
            res.put("message", "Roadmap update successful");
            res.put("roadmap", roadmap);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 500);
            res.put("message", "Roadmap update failed");
            return ResponseEntity.ok(res);
        }
    }

    // roadmapRouter.get("/all", ...)
    @GetMapping("/all")
    public ResponseEntity<Map<String, Object>> all(HttpServletRequest request) {
        try {
            String userId = (String) request.getAttribute(UserAuthFilter.USER_ID_ATTRIBUTE);
            List<Roadmap> roadmaps = roadmapRepository.findByUserOrderByCreatedAtDesc(userId);

            Map<String, Object> res = new HashMap<>();
            res.put("status", 200);
            res.put("message", "Roadmaps fetched successfully");
            res.put("roadmaps", roadmaps == null ? List.of() : roadmaps);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 500);
            res.put("message", "Error fetching roadmaps");
            return ResponseEntity.ok(res);
        }
    }

    // roadmapRouter.post("/verify-node", ...)
    @PostMapping("/verify-node")
    public ResponseEntity<Map<String, Object>> verifyNode(@RequestBody Map<String, Object> body) {
        try {
            String roadmapId = String.valueOf(body.get("roadmapId"));
            String nodeId = String.valueOf(body.get("nodeId"));
            String githubRepoUrl = body.get("githubRepoUrl") == null ? null : String.valueOf(body.get("githubRepoUrl"));

            if (githubRepoUrl == null) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 400);
                res.put("message", "GitHub repository URL is required");
                return ResponseEntity.ok(res);
            }

            // Extract owner and repo from URL: https://github.com/owner/repo
            Matcher matcher = GITHUB_URL_REGEX.matcher(githubRepoUrl);
            if (!matcher.find()) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 400);
                res.put("message", "Invalid GitHub URL");
                return ResponseEntity.ok(res);
            }

            String owner = matcher.group(1);
            String repo = matcher.group(2).replace(".git", "");

            try {
                JsonNode githubRes = restTemplate.getForObject(
                        "https://api.github.com/repos/" + owner + "/" + repo, JsonNode.class);

                // axios throws on non-2xx, so reaching here implies HTTP 200 (repo exists)
                Optional<Roadmap> found = roadmapRepository.findById(roadmapId);
                if (found.isEmpty()) {
                    Map<String, Object> res = new HashMap<>();
                    res.put("status", 404);
                    res.put("message", "Roadmap not found");
                    return ResponseEntity.ok(res);
                }
                Roadmap roadmap = found.get();

                int nodeIndex = indexOfNode(roadmap, nodeId);
                if (nodeIndex == -1) {
                    Map<String, Object> res = new HashMap<>();
                    res.put("status", 404);
                    res.put("message", "Node not found");
                    return ResponseEntity.ok(res);
                }

                roadmap.getNodes().get(nodeIndex).setStatus("completed");
                unlockOutgoingNodes(roadmap, nodeId);

                roadmapRepository.save(roadmap);

                Map<String, Object> res = new HashMap<>();
                res.put("status", 200);
                res.put("message", "Node verified and completed!");
                res.put("roadmap", roadmap);
                return ResponseEntity.ok(res);
            } catch (Exception ghError) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 400);
                res.put("message", "Could not verify repository. Make sure it is public and exists.");
                return ResponseEntity.ok(res);
            }
        } catch (Exception error) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 500);
            res.put("message", "Verification failed");
            res.put("error", error.getMessage());
            return ResponseEntity.ok(res);
        }
    }

    // ------- shared helpers (mirror the repeated inline logic in roadmap.js) -------

    private int indexOfNode(Roadmap roadmap, String nodeId) {
        List<Roadmap.RoadmapNode> nodes = roadmap.getNodes();
        for (int i = 0; i < nodes.size(); i++) {
            if (Objects.equals(nodes.get(i).getId(), nodeId)) return i;
        }
        return -1;
    }

    private void unlockOutgoingNodes(Roadmap roadmap, String nodeId) {
        List<Roadmap.RoadmapEdge> outgoingEdges = roadmap.getEdges().stream()
                .filter(edge -> Objects.equals(edge.getSource(), nodeId))
                .toList();

        for (Roadmap.RoadmapEdge edge : outgoingEdges) {
            int targetIndex = indexOfNode(roadmap, edge.getTarget());
            if (targetIndex != -1 && "locked".equals(roadmap.getNodes().get(targetIndex).getStatus())) {
                roadmap.getNodes().get(targetIndex).setStatus("pending");
            }
        }
    }

    private String textOrDefault(JsonNode node, String field, String def) {
        if (node == null) return def;
        JsonNode v = node.get(field);
        return (v == null || v.isNull()) ? def : v.asText();
    }

    private List<Roadmap.Resource> parseResources(JsonNode resourcesNode) {
        List<Roadmap.Resource> resources = new ArrayList<>();
        if (resourcesNode != null && resourcesNode.isArray()) {
            for (JsonNode r : resourcesNode) {
                Roadmap.Resource resource = new Roadmap.Resource();
                resource.setTitle(textOrDefault(r, "title", null));
                resource.setUrl(textOrDefault(r, "url", null));
                resources.add(resource);
            }
        }
        return resources;
    }
}
