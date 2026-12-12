package dormfix_backend.model;

import java.time.Instant;

public record StatusHistory(
        MaintenanceStatus status,
        Instant changedAt,
        String changedBy,
        String note
) {
}
