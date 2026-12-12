package dormfix_backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Service
public class BrevoEmailService {
    private static final Logger log = LoggerFactory.getLogger(BrevoEmailService.class);

    @Value("${brevo.api-key:}")
    private String apiKey;

    @Value("${brevo.sender-email:noreply@dormfix.local}")
    private String senderEmail;

    @Value("${brevo.sender-name:DormFix}")
    private String senderName;

    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    @Async
    public void sendEmail(String recipientEmail, String recipientName, String subject, String htmlContent) {
        if (!isConfigured() || recipientEmail == null || recipientEmail.isBlank()) {
            return;
        }

        Map<String, Object> body = Map.of(
                "sender", Map.of("name", senderName, "email", senderEmail),
                "to", List.of(Map.of("email", recipientEmail, "name",
                        recipientName == null || recipientName.isBlank() ? recipientEmail : recipientName)),
                "subject", subject,
                "htmlContent", htmlContent
        );

        try {
            RestClient.create("https://api.brevo.com")
                    .post()
                    .uri("/v3/smtp/email")
                    .header("api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.error("Failed to send Brevo email to {}", recipientEmail, ex);
        }
    }

    public void sendRequestConfirmation(String recipientEmail, String requestId) {
        sendEmail(
                recipientEmail,
                "DormFix Tenant",
                "Maintenance request submitted",
                "<h2>Maintenance Request Submitted</h2>"
                        + "<p>Your maintenance request <strong>" + requestId + "</strong> was received.</p>"
                        + "<p>The request status is currently <strong>Pending</strong>.</p>"
        );
    }

    public void sendStatusUpdate(String recipientEmail, String requestId, String status) {
        sendEmail(
                recipientEmail,
                "DormFix Tenant",
                "Maintenance request status updated",
                "<h2>Maintenance Request Updated</h2>"
                        + "<p>Request <strong>" + requestId + "</strong> is now "
                        + "<strong>" + status + "</strong>.</p>"
        );
    }

    public void sendAssignmentNotification(String recipientEmail, String requestId) {
        sendEmail(
                recipientEmail,
                "DormFix Maintenance Staff",
                "New maintenance request assigned",
                "<h2>New Maintenance Assignment</h2>"
                        + "<p>A maintenance request has been assigned to you.</p>"
                        + "<p>Request ID: <strong>" + requestId + "</strong></p>"
        );
    }
}
