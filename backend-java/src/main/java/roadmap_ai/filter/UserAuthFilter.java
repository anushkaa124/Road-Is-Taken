package roadmap_ai.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import roadmap_ai.util.JwtUtil;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Mirrors backend/middleware/user.js -> userMiddleware
 *
 *   const token = req.cookies.token || req.headers.authorization;
 *   if (!token) -> 403 "Authentication token missing"
 *   try { jwt.verify(token, JWT_USER_PASSWORD); req.userId = response.id; next(); }
 *   catch (e) -> 403 "Invalid or expired token"
 */
@Component
public class UserAuthFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public static final String USER_ID_ATTRIBUTE = "userId";

    public UserAuthFilter(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
                // Allow CORS preflight requests
if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
    response.setStatus(HttpServletResponse.SC_OK);
    filterChain.doFilter(request, response);
    return;
}
        String token = extractCookieToken(request);
        if (token == null) {
            token = request.getHeader("Authorization");
        }

        if (token == null) {
            writeJsonError(response, 403, "Authentication token missing");
            return;
        }

        try {
            Claims claims = jwtUtil.verify(token);
            request.setAttribute(USER_ID_ATTRIBUTE, claims.get("id", String.class));
            filterChain.doFilter(request, response);
        } catch (JwtException | IllegalArgumentException e) {
            writeJsonError(response, 403, "Invalid or expired token");
        }
    }

    private String extractCookieToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if ("token".equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private void writeJsonError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_OK); // original code uses res.status(403).json(...) but express res.status sets HTTP status too
        response.setStatus(status);
        response.setContentType("application/json");
        Map<String, Object> body = new HashMap<>();
        body.put("status", status);
        body.put("message", message);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
