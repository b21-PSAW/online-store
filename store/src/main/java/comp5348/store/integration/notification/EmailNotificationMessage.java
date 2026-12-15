package comp5348.store.integration.notification;

/** JSON payload sent to EmailService; the Store business core supplies the notification content. */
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
