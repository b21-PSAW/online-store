package comp5348.store.integration.notification;

/**
 * Sends an email notification to EmailService (queue {@code email.notifications}).
 * <p>
 * <b>Owner: C</b> (implements the Store-side publisher). <b>Caller: A</b>, which decides when and what to send.
 * EmailService itself (the consumer) is owned by D.
 * <p>
 * The implementation adds {@code eventId}, {@code eventType} = EMAIL_NOTIFICATION and {@code occurredAt}.
 * Email must never fail the main flow: implementations log and swallow publishing errors.
 */
public interface NotificationPublisher {

    void send(EmailNotification email);
}
