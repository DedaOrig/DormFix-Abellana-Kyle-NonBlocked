package dormfix_backend.dto;

import jakarta.validation.constraints.NotBlank;

public record UpdateMaintenanceRequestRequest(
        @NotBlank String category,
        @NotBlank String description,
        @NotBlank String location
) {
}
