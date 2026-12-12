package dormfix_backend.dto;

public record DashboardSummary(
        long total,
        long pending,
        long inProgress,
        long completed
) {
}
