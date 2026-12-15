package comp5348.emailservice.integration;

/** Store's email.notifications JSON payload, represented locally by EmailService. */
public record EmailNotificationMessage(
        String eventId,
        String eventType,
        long orderId,
        String occurredAt,
        String recipientEmail,
        EmailTemplate template,
        String subject,
        String body) {
}
