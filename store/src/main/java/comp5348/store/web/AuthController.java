package comp5348.store.web;

import comp5348.store.web.AuthenticationService.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationService authentication;

    public AuthController(AuthenticationService authentication) {
        this.authentication = authentication;
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest login, HttpServletRequest request) {
        AuthenticatedUser user = authentication.authenticate(login.username(), login.password());

        HttpSession existingSession = request.getSession(false);
        if (existingSession != null) {
            existingSession.invalidate();
        }

        HttpSession authenticatedSession = request.getSession(true);
        authenticatedSession.setAttribute(ApiSecurityInterceptor.SESSION_USER_ID, user.id());
        return new AuthResponse(user);
    }

    @GetMapping("/me")
    public AuthResponse me(HttpServletRequest request) {
        long userId = (long) request.getAttribute(ApiSecurityInterceptor.REQUEST_USER_ID);
        AuthenticatedUser user = authentication.findById(userId).orElseGet(() -> {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication required.");
        });
        return new AuthResponse(user);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    public record LoginRequest(
            @NotBlank @Size(max = 50) String username,
            @NotBlank @Size(max = 200) String password) {
    }

    public record AuthResponse(AuthenticatedUser user) {
    }
}
