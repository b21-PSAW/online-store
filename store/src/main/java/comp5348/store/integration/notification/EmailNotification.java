package comp5348.store.integration.notification;

/** Maps 1:1 to the EMAIL_NOTIFICATION JSON payload. Subject/body are written by A. */
public record EmailNotification(
        long orderId,
        String recipientEmail,
        EmailTemplate template,
        String subject,
        String body) {
}
