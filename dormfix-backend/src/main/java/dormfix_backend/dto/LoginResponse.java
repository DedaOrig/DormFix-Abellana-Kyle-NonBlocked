package dormfix_backend.dto;

public record LoginResponse(
        String id,
        String name,
        String email,
        String role,
        String token
) {
}
