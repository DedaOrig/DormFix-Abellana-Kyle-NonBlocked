package dormfix_backend.service;

import dormfix_backend.model.UserAccount;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SessionService {
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public record Session(UserAccount user, Instant expiresAt) {}

    public String createSession(UserAccount user) {
        String token = UUID.randomUUID().toString();
        sessions.put(token, new Session(user, Instant.now().plus(8, ChronoUnit.HOURS)));
        return token;
    }

    public Session getSession(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return null;
        }
        Session session = sessions.get(authorization.substring(7).trim());
        if (session == null || session.expiresAt().isBefore(Instant.now())) {
            if (session != null) sessions.remove(authorization.substring(7).trim());
            return null;
        }
        return session;
    }

    public void invalidate(String authorization) {
        if (authorization != null && authorization.startsWith("Bearer ")) {
            sessions.remove(authorization.substring(7).trim());
        }
    }
}
