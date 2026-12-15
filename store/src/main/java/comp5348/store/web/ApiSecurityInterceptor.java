package comp5348.store.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class ApiSecurityInterceptor implements HandlerInterceptor {

    static final String SESSION_USER_ID = "authenticatedUserId";
    public static final String REQUEST_USER_ID = ApiSecurityInterceptor.class.getName() + ".userId";

    private static final Set<String> STATE_CHANGING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final ObjectMapper objectMapper;
    private final Set<String> trustedOrigins;

    public ApiSecurityInterceptor(
            ObjectMapper objectMapper,
            @Value("${store.web.security.trusted-origins:http://localhost:5173}") String trustedOrigins) {
        this.objectMapper = objectMapper;
        this.trustedOrigins = Arrays.stream(trustedOrigins.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String method = request.getMethod();
        String path = request.getRequestURI();

        if (STATE_CHANGING_METHODS.contains(method)) {
            if (!"XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
                return reject(response, HttpStatus.FORBIDDEN, "FORBIDDEN", "Request is not permitted.");
            }

            String origin = request.getHeader("Origin");
            if (origin != null && ("null".equals(origin) || !trustedOrigins.contains(origin))) {
                return reject(response, HttpStatus.FORBIDDEN, "FORBIDDEN", "Request is not permitted.");
            }
        }

        if (isPublic(method, path)) {
            return true;
        }

        HttpSession session = request.getSession(false);
        Object userId;
        try {
            userId = session == null ? null : session.getAttribute(SESSION_USER_ID);
        } catch (IllegalStateException exception) {
            userId = null;
        }

        if (!(userId instanceof Long verifiedUserId)) {
            return reject(response, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication required.");
        }

        request.setAttribute(REQUEST_USER_ID, verifiedUserId);
        return true;
    }

    private static boolean isPublic(String method, String path) {
        return ("POST".equals(method) && "/api/auth/login".equals(path))
                || ("GET".equals(method) && "/api/products".equals(path));
    }

    private boolean reject(HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), ApiError.of(status, code, message));
        return false;
    }
}
