package dormfix_backend.model;

import java.time.Instant;

public record MaintenanceTransaction(
        String id,
        String requestId,
        String tenantId,
        String maintenanceStaffId,
        String actorId,
        String actorRole,
        String action,
        MaintenanceStatus status,
        Instant occurredAt,
        String note,
        String category,
        String location
) {
}
