package roadmap_ai.model;

import lombok.Data;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Mirrors backend/db/db.js -> roadmapSchema (+ nested nodeSchema / edgeSchema)
 */
@Data
@Document(collection = "roadmaps")
public class Roadmap {

    @Id
    private String id;

    /** ObjectId ref to User, stored as the user's id string (mirrors `user: { type: ObjectId, ref: "User" }`) */
    private String user;

    private String domain;

    /** enum: "normal" | "resume" | "github" | "oss", default "normal" */
    private String type = "normal";

    private List<RoadmapNode> nodes = new ArrayList<>();

    private List<RoadmapEdge> edges = new ArrayList<>();

    @Field("createdAtLegacy")
    private Instant legacyCreatedAt = Instant.now(); // mirrors `createdAt: { type: Date, default: Date.now }`

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    @Data
    public static class RoadmapNode {
        private String id; // "node-1"
        private String type; // "topic" or "project"
        private NodeData data;
        /** enum: "locked" | "pending" | "completed", default "locked" */
        private String status = "locked";
        private Position position;
    }

    @Data
    public static class NodeData {
        private String label; // "Learn useEffect"
        private String estimatedTime;
        private List<Resource> resources = new ArrayList<>();
        private String description;
        private String projectIdea;
    }

    @Data
    public static class Resource {
        private String title;
        private String url;
    }

    @Data
    public static class Position {
        private Double x;
        private Double y;
    }

    @Data
    public static class RoadmapEdge {
        private String id;
        private String source;
        private String target;
    }
}
