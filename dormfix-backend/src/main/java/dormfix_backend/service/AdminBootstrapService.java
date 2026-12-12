package dormfix_backend.service;

import dormfix_backend.model.UserAccount;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class AdminBootstrapService implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapService.class);

    private final InMemoryStore store;
    private final PasswordEncoder passwordEncoder;
    private final String name;
    private final String email;
    private final String password;

    public AdminBootstrapService(
            InMemoryStore store,
            PasswordEncoder passwordEncoder,
            @Value("${dormfix.bootstrap-admin.name:}") String name,
            @Value("${dormfix.bootstrap-admin.email:}") String email,
            @Value("${dormfix.bootstrap-admin.password:}") String password
    ) {
        this.store = store;
        this.passwordEncoder = passwordEncoder;
        this.name = name.trim();
        this.email = email.trim().toLowerCase();
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean hasName = !name.isBlank();
        boolean hasEmail = !email.isBlank();
        boolean hasPassword = !password.isBlank();
        if (!hasName && !hasEmail && !hasPassword) {
            log.info("No bootstrap administrator configured");
            return;
        }
        if (!hasName || !hasEmail || !hasPassword || password.length() < 12) {
            throw new IllegalStateException(
                    "Configure ADMIN_NAME, ADMIN_EMAIL, and ADMIN_INITIAL_PASSWORD "
                            + "with a password of at least 12 characters"
            );
        }

        if (!store.findUsersByRole("ADMIN").isEmpty()) {
            log.info("Administrator already exists; bootstrap account was not created");
            return;
        }
        if (store.findUserByEmail(email) != null) {
            throw new IllegalStateException(
                    "Bootstrap administrator email is already used by a non-admin account"
            );
        }

        UserAccount admin = new UserAccount();
        admin.setId(UUID.randomUUID().toString());
        admin.setName(name);
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setRole("ADMIN");
        admin.setCreatedAt(Instant.now());
        store.saveUser(admin);
        log.info("Created initial administrator account for {}", email);
    }
}
