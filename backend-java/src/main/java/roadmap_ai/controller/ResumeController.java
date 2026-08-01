package roadmap_ai.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import roadmap_ai.filter.UserAuthFilter;
import roadmap_ai.model.Roadmap;
import roadmap_ai.repository.RoadmapRepository;
import roadmap_ai.service.GroqService;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Mirrors backend/routes/resume.js
 */
@RestController
@RequestMapping("/api/v1/resume")
public class ResumeController {

    private static final String UPLOAD_DIR = "./backend/uploads";

    private final RoadmapRepository roadmapRepository;
    private final GroqService groqService;
    private final ObjectMapper objectMapper;

    public ResumeController(RoadmapRepository roadmapRepository, GroqService groqService, ObjectMapper objectMapper) {
        this.roadmapRepository = roadmapRepository;
        this.groqService = groqService;
        this.objectMapper = objectMapper;
    }

    // resumeRouter.post("/analyse", upload.single("resume"), ...)
    @PostMapping("/analyse")
    public ResponseEntity<Map<String, Object>> analyse(@RequestParam(value = "resume", required = false) MultipartFile resume,
                                                         @RequestParam(value = "domain", required = false) String domain,
                                                         HttpServletRequest request)
                                                         { System.out.println("===== RESUME ANALYSE CALLED =====");
        Path filePath = null;
        try {
            String userId = (String) request.getAttribute(UserAuthFilter.USER_ID_ATTRIBUTE);
            System.out.println("Step 1");
            if (resume == null || resume.isEmpty()) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 400);
                res.put("message", "PDF file is required");
                return ResponseEntity.ok(res);
            }

            // Mirrors multer fileFilter: only application/pdf allowed
            if (!"application/pdf".equals(resume.getContentType())) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 400);
                res.put("message", "PDF file is required");
                return ResponseEntity.ok(res);
            }

            // Mirrors multer diskStorage: destination ./backend/uploads, filename `${Date.now()}-${originalname}`
            File uploadDir = new File(UPLOAD_DIR);
            if (!uploadDir.exists()) {
                uploadDir.mkdirs();
            }
            String filename = System.currentTimeMillis() + "-" + resume.getOriginalFilename();
            filePath = Path.of(UPLOAD_DIR, filename);
            resume.transferTo(filePath);
           System.out.println("Step 2");
            if (domain == null || domain.isBlank()) {
                // Clean up if domain is missing
                deleteIfExists(filePath);
                Map<String, Object> res = new HashMap<>();
                res.put("status", 400);
                res.put("message", "Target domain is required");
                return ResponseEntity.ok(res);
            }

            String resumeText;
            try {
                byte[] fileBuffer = Files.readAllBytes(filePath);
                resumeText = extractPdfText(fileBuffer);
                System.out.println("Step 3");
                resumeText = resumeText.replaceAll("\\n+", " ").replaceAll("\\s+", " ").trim();

                if (resumeText.length() > 10000) {
                    resumeText = resumeText.substring(0, 10000) + "...";
                }
            } catch (Exception parseError) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 500);
                res.put("message", "Failed to read pdf");
                return ResponseEntity.ok(res);
            } finally {
                deleteIfExists(filePath);
            }

            // ============ PHASE 1: Analyze Resume & Generate Structure ============
            String phase1Prompt = """
                Act as a Senior Engineering Mentor.
                The user wants to learn: "%s".

                Here is their RESUME (parsed text):
                "%s"

                --- INSTRUCTIONS ---
                1. **Analyze** the resume to understand their *current* verified tech stack.
                2. **Compare** it against requirements for "%s".
                3. **Identify Gaps**: What strictly needs to be learned?
                4. **Construct a LIGHTWEIGHT Roadmap Structure (DAG)**:
   - Generate ONLY 6 nodes maximum.
   - Keep the roadmap concise.
   - If user *already knows* a prerequisite, mark as "completed".
   - New essential topics: "pending". Future advanced: "locked".

5. Return ONLY valid JSON. No markdown. Keep it lightweight - details come later.
                JSON FORMAT:
                {
                    "nodes": [
                        { "id": "node-1", "label": "Topic Name", "status": "completed" | "pending" | "locked" }
                    ],
                    "edges": [
                        { "id": "e1-2", "source": "node-1", "target": "node-2" }
                    ]
                }
            """.formatted(domain, resumeText, domain);

            String phase1Text = groqService.chatCompletionWithRetry(phase1Prompt);
            System.out.println("Step 4");
            if (phase1Text == null) phase1Text = "";
            JsonNode structure = groqService.parseJsonResponse(phase1Text);
            System.out.println("Step 5");
System.out.println("Phase 1 completed.");
System.out.println("Step 6");
            // ============ PHASE 2: Enrich Nodes in Batches ============
            int batchSize = 3;
            Map<String, JsonNode> enrichedDetails = new LinkedHashMap<>();
            List<JsonNode> structureNodes = new ArrayList<>();
            structure.get("nodes").forEach(structureNodes::add);

            for (int i = 0; i < structureNodes.size(); i += batchSize) {
                List<JsonNode> batch = structureNodes.subList(i, Math.min(i + batchSize, structureNodes.size()));
                String batchLabels = batch.stream()
                        .map(n -> "- ID: " + n.get("id").asText() + ", Topic: " + n.get("label").asText()
                                + ", Status: " + n.get("status").asText())
                        .collect(Collectors.joining("\n"));

                String phase2Prompt = """
                    You are enriching learning roadmap nodes for someone learning: "%s".

                    For each topic below, provide learning details. For "completed" topics, keep it brief.

                    TOPICS:
                    %s

                    Return ONLY valid JSON. No markdown.
                    Format:
                    {
                        "<id>": {
                            "description": "Brief 1-2 sentence explanation",
                            "estimatedTime": "e.g. 0 hours for completed, 4 Hours, 2 Days for new topics",
                            
                        }
                    }
                """.formatted(domain, batchLabels);

                String phase2Text = groqService.chatCompletionWithRetry(phase2Prompt);
                if (phase2Text == null) phase2Text = "";
                JsonNode batchDetails = groqService.parseJsonResponse(phase2Text);
                batchDetails.fields().forEachRemaining(entry -> enrichedDetails.put(entry.getKey(), entry.getValue()));
            }
            System.out.println("Step 7");

            // ============ Merge Structure + Details ============
            List<Roadmap.RoadmapNode> nodesWithPos = new ArrayList<>();
            for (int index = 0; index < structureNodes.size(); index++) {
                JsonNode node = structureNodes.get(index);
                String nodeId = node.hasNonNull("id") ? node.get("id").asText() : ("node-" + index);
                JsonNode details = enrichedDetails.getOrDefault(nodeId, objectMapper.createObjectNode());

                String rawStatus = node.hasNonNull("status") ? node.get("status").asText() : "locked";
                String status = rawStatus.toLowerCase();
                if (!List.of("completed", "pending", "locked").contains(status)) {
                    status = "locked";
                }

                Roadmap.RoadmapNode rn = new Roadmap.RoadmapNode();
                rn.setId(nodeId);
                rn.setType("topic");

                Roadmap.Position pos = new Roadmap.Position();
                pos.setX(0.0);
                pos.setY((double) (index * 100));
                rn.setPosition(pos);

                Roadmap.NodeData data = new Roadmap.NodeData();
                data.setLabel(node.hasNonNull("label") ? node.get("label").asText() : null);
                data.setDescription(textOrDefault(details, "description", ""));
                data.setEstimatedTime(textOrDefault(details, "estimatedTime", "TBD"));
                data.setResources(parseResources(details.get("resources")));
                data.setProjectIdea(textOrDefault(details, "projectIdea", ""));
                rn.setData(data);

                rn.setStatus(status);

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
            newRoadmap.setDomain("Resume Analysis: " + domain);
            newRoadmap.setType("resume");
            newRoadmap.setNodes(nodesWithPos);
            newRoadmap.setEdges(edges);

            roadmapRepository.save(newRoadmap);
            System.out.println("Step 8");
            Map<String, Object> res = new HashMap<>();
            res.put("status", 200);
            res.put("message", "Resume analyzed and roadmap generated successfully");
            res.put("newRoadmap", newRoadmap);
            return ResponseEntity.ok(res);
       } catch (Exception error) {

    error.printStackTrace();

    deleteIfExists(filePath);

    Map<String, Object> res = new HashMap<>();
    res.put("status",500);
    res.put("message",error.getMessage());

    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(res);
}
    }

    /** Mirrors PdfData.extract(fileBuffer, { get: { pages:true, text:true } }).text.join(" ") */
    private String extractPdfText(byte[] fileBuffer) throws IOException {
        try (PDDocument document = Loader.loadPDF(fileBuffer)) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document);
        }
    }

    private void deleteIfExists(Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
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
