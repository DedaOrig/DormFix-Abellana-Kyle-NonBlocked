package dormfix_backend.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.List;

public record CreateMaintenanceRequestRequest(
        @NotBlank String category,
        @NotBlank String description,
        @NotBlank String location,
        List<String> photoUrls
) {
}
