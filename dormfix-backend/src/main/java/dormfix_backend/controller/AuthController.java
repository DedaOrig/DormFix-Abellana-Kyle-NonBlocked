package dormfix_backend.controller;

import dormfix_backend.dto.LoginRequest;
import dormfix_backend.dto.LoginResponse;
import dormfix_backend.dto.RegisterRequest;
import dormfix_backend.dto.UpdateAccountRequest;
import dormfix_backend.dto.PasswordRecoveryRequest;
import dormfix_backend.dto.PasswordResetRequest;
import dormfix_backend.model.UserAccount;
import dormfix_backend.service.InMemoryStore;
import dormfix_backend.service.SessionService;
import dormfix_backend.service.BrevoEmailService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final InMemoryStore store;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessionService;
    private final BrevoEmailService emailService;
    private final Map<String, String> resetTokens = new ConcurrentHashMap<>();

    public AuthController(InMemoryStore store, PasswordEncoder passwordEncoder,
                          SessionService sessionService, BrevoEmailService emailService) {
        this.store = store;
        this.passwordEncoder = passwordEncoder;
        this.sessionService = sessionService;
        this.emailService = emailService;
    }

    @PostMapping("/register")
    public ResponseEntity<LoginResponse> register(@Valid @RequestBody RegisterRequest request) {
        if (store.findUserByEmail(request.email()) != null) {
            throw new IllegalArgumentException("An account with this email already exists");
        }

        String role = "TENANT";

        UserAccount user = new UserAccount();
        user.setId(UUID.randomUUID().toString());
        user.setName(request.name().trim());
        user.setEmail(request.email().trim().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(role);
        user.setCreatedAt(Instant.now());
        store.saveUser(user);
        String token = sessionService.createSession(user);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new LoginResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(), token));
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        UserAccount user = store.findUserByEmail(request.email());
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid email or password");
        }
        String token = sessionService.createSession(user);
        return new LoginResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(), token);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        if (sessionService.getSession(authorization) == null) {
            throw new IllegalArgumentException("Invalid or expired session");
        }
        sessionService.invalidate(authorization);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/account")
    public LoginResponse updateAccount(
            @Valid @RequestBody UpdateAccountRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireSession(authorization);
        UserAccount user = session.user();
        user.setName(request.name().trim());
        if (request.newPassword() != null && !request.newPassword().isBlank()) {
            user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        }
        store.saveUser(user);
        return new LoginResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(), authorization.substring(7));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, String>> forgotPassword(
            @Valid @RequestBody PasswordRecoveryRequest request
    ) {
        UserAccount user = store.findUserByEmail(request.email());
        if (user != null) {
            String resetToken = UUID.randomUUID().toString();
            resetTokens.put(resetToken, user.getEmail());
            emailService.sendEmail(
                    user.getEmail(),
                    user.getName(),
                    "DormFix password reset",
                    "<h2>Password Reset</h2><p>Use this reset token: <strong>" + resetToken + "</strong></p>"
            );
        }
        return ResponseEntity.ok(Map.of("message", "If the account exists, password recovery instructions were sent."));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, String>> resetPassword(
            @Valid @RequestBody PasswordResetRequest request
    ) {
        String email = resetTokens.remove(request.resetToken());
        if (email == null) {
            throw new IllegalArgumentException("Invalid or expired reset token");
        }
        UserAccount user = store.findUserByEmail(email);
        if (user == null) {
            throw new IllegalArgumentException("Account not found");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        store.saveUser(user);
        return ResponseEntity.ok(Map.of("message", "Password updated successfully"));
    }

    @PostMapping("/users")
    public ResponseEntity<LoginResponse> createManagedUser(
            @Valid @RequestBody RegisterRequest request,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        SessionService.Session session = requireSession(authorization);
        if (!"ADMIN".equals(session.user().getRole())) {
            throw new IllegalArgumentException("Only administrators can create accounts");
        }
        if (store.findUserByEmail(request.email()) != null) {
            throw new IllegalArgumentException("An account with this email already exists");
        }
        String role = request.role() == null ? "" : request.role().trim().toUpperCase();
        if (!role.equals("ADMIN") && !role.equals("MAINTENANCE_STAFF")) {
            throw new IllegalArgumentException("Managed accounts must use ADMIN or MAINTENANCE_STAFF");
        }

        UserAccount user = new UserAccount();
        user.setId(UUID.randomUUID().toString());
        user.setName(request.name().trim());
        user.setEmail(request.email().trim().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(role);
        user.setCreatedAt(Instant.now());
        store.saveUser(user);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new LoginResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(), null));
    }

    private SessionService.Session requireSession(String authorization) {
        SessionService.Session session = sessionService.getSession(authorization);
        if (session == null) throw new IllegalArgumentException("Invalid or expired session");
        return session;
    }
}
