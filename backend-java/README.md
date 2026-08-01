# roadmap-ai (Java / Spring Boot backend)

This is a 1:1 Java port of the original Node/Express backend. Every route, validation
rule, JWT/cookie behavior, MongoDB schema, and response shape (including status-code
quirks) has been preserved exactly — only the language/framework changed.

## Route mapping

| Node (Express)                          | Java (Spring Boot)                              |
|------------------------------------------|--------------------------------------------------|
| `index.js`                                | `RoadmapAiApplication.java` + `config/*`         |
| `middleware/user.js`                      | `filter/UserAuthFilter.java`                      |
| `config.js` / `.env`                      | `application.properties` / `.env`                 |
| `db/db.js` (userSchema, roadmapSchema)    | `model/User.java`, `model/Roadmap.java`          |
| `routes/user.js`                          | `controller/UserController.java`                  |
| `routes/github.js`                        | `controller/GithubController.java`                |
| `routes/roadmap.js`                       | `controller/RoadmapController.java`               |
| `routes/resume.js`                        | `controller/ResumeController.java`                |
| `routes/oss.js`                           | `controller/OssController.java`                   |
| Groq SDK + `retryWithBackoff` (duplicated in 3 route files) | `service/GroqService.java` (shared, same logic) |
| `pdfdataextract` (PDF text extraction)    | Apache PDFBox                                     |
| `jsonwebtoken`                            | `io.jsonwebtoken` (jjwt)                          |
| `bcrypt`                                  | `spring-security-crypto` (BCryptPasswordEncoder)  |
| `zod` validation                          | manual length checks (same min/max rules)         |
| `multer`                                  | Spring `MultipartFile`, same disk storage path/filename pattern |

## Preserved behaviors/quirks (intentionally NOT "fixed")

- Almost every endpoint returns **HTTP 200** with a `status` field inside the JSON body
  (this mirrors `res.json(...)` being called without `res.status(...)` in the original).
  The one exception (`resume.js`'s outer catch → HTTP 500) is preserved too.
- `jwt.sign` does not set an expiration claim — tokens never expire, same as before.
- `Authorization` header is read as the raw token (no `Bearer ` prefix stripping).
- In `oss.js`, the roadmap document was created with extra `repoUrl`/`language` fields
  that aren't declared in the Mongoose schema, so (under Mongoose's default strict mode)
  they were silently dropped and never persisted/returned. Same result here — the Java
  `Roadmap` model simply doesn't have those fields either.
- `github.js`'s missing-`githubHandle` branch calls `res.json(...)` without `return`, so
  execution continues into the GitHub API call anyway — preserved as-is.

## Running locally

1. Fill in `.env` (already copied from the original project) with real credentials.
   **The `.env` bundled with the uploaded project contained live-looking MongoDB,
   JWT, and Groq credentials — rotate/regenerate those before deploying anywhere,
   since they were exposed in the zip you shared.**
2. `./mvnw spring-boot:run`
3. Server listens on port `3000`, same as the original (`app.listen(3000, ...)`).
