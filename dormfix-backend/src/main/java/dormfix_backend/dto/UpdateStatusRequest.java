package dormfix_backend.dto;

import dormfix_backend.model.MaintenanceStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateStatusRequest(
        @NotNull MaintenanceStatus status,
        String note
) {
}
