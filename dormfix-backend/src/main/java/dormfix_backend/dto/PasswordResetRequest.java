package dormfix_backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PasswordResetRequest(
        @NotBlank String resetToken,
        @Size(min = 8) String newPassword
) {
}
