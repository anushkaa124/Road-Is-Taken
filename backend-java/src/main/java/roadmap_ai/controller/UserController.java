package roadmap_ai.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import roadmap_ai.filter.UserAuthFilter;
import roadmap_ai.model.User;
import roadmap_ai.repository.UserRepository;
import roadmap_ai.util.JwtUtil;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Mirrors backend/routes/user.js
 */
@RestController
@RequestMapping("/api/v1/user")
public class UserController {

    private final UserRepository userRepository;
    private final JwtUtil jwtUtil;
    private final BCryptPasswordEncoder bCryptPasswordEncoder = new BCryptPasswordEncoder(10);

    public UserController(UserRepository userRepository, JwtUtil jwtUtil) {
        this.userRepository = userRepository;
        this.jwtUtil = jwtUtil;
    }

    // userRouter.post("/sign-up", ...)
    @PostMapping("/sign-up")
    public ResponseEntity<Map<String, Object>> signUp(@RequestBody Map<String, Object> body) {
        try {
            String email = asString(body.get("email"));
            String password = asString(body.get("password"));
            String username = asString(body.get("username"));

            // Mirrors zod: z.object({ email: min(3).max(100), password: min(3).max(50), username: min(3).max(30) })
            if (!valid(email, 3, 100) || !valid(password, 3, 50) || !valid(username, 3, 30)) {
                Map<String, Object> res = new HashMap<>();
                res.put("message", "Incorrect format");
                res.put("error", "Validation failed");
                return ResponseEntity.ok(res);
            }

            String hashedPassword = bCryptPasswordEncoder.encode(password);

            User user = new User();
            user.setEmail(email);
            user.setPassword(hashedPassword);
            user.setUsername(username);
            userRepository.save(user);

            Map<String, Object> res = new HashMap<>();
            res.put("status", 200);
            res.put("message", "sign up endpoint hit");
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 403);
            res.put("message", "Failed to sign up user");
            return ResponseEntity.ok(res);
        }
    }

    // userRouter.post("/sign-in", ...)
    @PostMapping("/sign-in")
    public ResponseEntity<Map<String, Object>> signIn(@RequestBody Map<String, Object> body,
                                                        HttpServletResponse httpResponse) {
        try {
            String email = asString(body.get("email"));
            String password = asString(body.get("password"));

            // Mirrors zod: z.object({ email: min(3).max(100), password: min(3).max(50) })
            if (!valid(email, 3, 100) || !valid(password, 3, 50)) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 400);
                res.put("message", "Incorrect format");
                res.put("error", "Validation failed");
                return ResponseEntity.ok(res);
            }

            Optional<User> found = userRepository.findByEmail(email);
            if (found.isEmpty()) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 403);
                res.put("message", "Invalid credentials");
                return ResponseEntity.ok(res);
            }

            User user = found.get();
            boolean checkPassword = bCryptPasswordEncoder.matches(password, user.getPassword());

            if (checkPassword) {
                String token = jwtUtil.sign(user.getId());

                ResponseCookie cookie = ResponseCookie.from("token", token)
                        .httpOnly(true)
                        .secure(false) // Set to true in production with HTTPS
                        .sameSite("Lax")
                        .path("/")
                        .build();
                httpResponse.addHeader("Set-Cookie", cookie.toString());

                Map<String, Object> res = new HashMap<>();
                res.put("status", 200);
                res.put("message", "Sign-in successfull");
                return ResponseEntity.ok(res);
            } else {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 403);
                res.put("message", "Invalid credentials");
                return ResponseEntity.ok(res);
            }
        } catch (Exception e) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 500);
            res.put("message", "Failed to sign in user");
            return ResponseEntity.ok(res);
        }
    }

    // userRouter.use(userMiddleware); userRouter.get("/me", ...)
    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(HttpServletRequest request) {
        try {
            String userId = (String) request.getAttribute(UserAuthFilter.USER_ID_ATTRIBUTE);
            Optional<User> found = userRepository.findById(userId);

            if (found.isEmpty()) {
                Map<String, Object> res = new HashMap<>();
                res.put("status", 404);
                res.put("message", "User not found");
                return ResponseEntity.ok(res);
            }

            User user = found.get();
            user.setPassword(null); // mirrors .select("-password")

            Map<String, Object> res = new HashMap<>();
            res.put("status", 200);
            res.put("user", user);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            Map<String, Object> res = new HashMap<>();
            res.put("status", 500);
            res.put("message", "Server error fetching user");
            return ResponseEntity.ok(res);
        }
    }

    private String asString(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private boolean valid(String s, int min, int max) {
        return s != null && s.length() >= min && s.length() <= max;
    }
}
