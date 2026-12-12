package dormfix_backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateAccountRequest(
        @NotBlank String name,
        @Size(min = 8) String newPassword
) {
}
