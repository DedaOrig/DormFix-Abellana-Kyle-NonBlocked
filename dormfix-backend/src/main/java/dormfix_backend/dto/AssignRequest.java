package dormfix_backend.dto;

import jakarta.validation.constraints.NotBlank;

public record AssignRequest(
        @NotBlank String staffId
) {
}
