package comp5348.store.web;

import comp5348.store.domain.User;
import comp5348.store.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class AuthenticationService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public AuthenticationService(UserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    public AuthenticatedUser authenticate(String username, String password) {
        User user = users.findByUsername(username)
                .filter(candidate -> passwordEncoder.matches(password, candidate.getPasswordHash()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                        "Invalid username or password."));
        return toAuthenticatedUser(user);
    }

    public Optional<AuthenticatedUser> findById(long userId) {
        return users.findById(userId).map(AuthenticationService::toAuthenticatedUser);
    }

    private static AuthenticatedUser toAuthenticatedUser(User user) {
        return new AuthenticatedUser(user.getId(), user.getUsername(), user.getEmail());
    }

    public record AuthenticatedUser(long id, String username, String email) {
    }
}
