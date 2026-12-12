package dormfix_backend.dto;

import java.time.Instant;

public record AccountSummary(
        String id,
        String name,
        String email,
        String role,
        Instant createdAt
) {
}
