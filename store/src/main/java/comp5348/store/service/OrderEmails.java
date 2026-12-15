package comp5348.store.service;

import comp5348.store.domain.FailureReason;
import comp5348.store.domain.Order;
import comp5348.store.integration.delivery.DeliveryStage;
import comp5348.store.integration.notification.EmailNotification;
import comp5348.store.integration.notification.EmailTemplate;
import org.springframework.stereotype.Component;

/** Builds the customer emails. Call inside a transaction (reads lazy user/product). */
@Component
public class OrderEmails {

    /** Order cancelled before delivery (payment failure or customer cancel). */
    public EmailNotification cancelled(Order o, FailureReason reason, String detail) {
        String why = switch (reason) {
            case PAYMENT_DECLINED -> "your payment was declined" + (detail != null ? " (" + detail + ")" : "");
            case PAYMENT_TIMEOUT -> "we could not confirm your payment with the bank in time";
            case CUSTOMER_CANCELLED -> "you cancelled it";
            default -> "it could not be processed";
        };
        String body = "Your order #" + o.getId() + " (" + item(o) + ") has been cancelled because " + why + ".";
        if (reason == FailureReason.PAYMENT_DECLINED) {
            body += " No money has been taken.";
        } else if (reason == FailureReason.PAYMENT_TIMEOUT) {
            // A timeout does not tell us whether the Bank completed the transfer.
            body += " If your account was charged, please contact us and we will arrange a refund.";
        }
        return email(o, EmailTemplate.ORDER_CANCELLED, "Your order #" + o.getId() + " has been cancelled", body);
    }

    /** Customer cancelled; mentions the refund if the order had been paid. */
    public EmailNotification cancelledByCustomer(Order o, boolean refundStarted) {
        String body = "Your order #" + o.getId() + " (" + item(o) + ") has been cancelled as requested.";
        if (refundStarted) {
            body += " A refund of " + money(o) + " is being processed; we will email you when it is complete.";
        }
        return email(o, EmailTemplate.ORDER_CANCELLED, "Your order #" + o.getId() + " has been cancelled", body);
    }

    public EmailNotification deliveryUpdate(Order o, DeliveryStage stage) {
        return switch (stage) {
            case PICKED_UP -> email(o, EmailTemplate.ORDER_PICKED_UP, "Your order #" + o.getId() + " has been picked up",
                    "Your " + item(o) + " has been picked up from our warehouse.");
            case IN_TRANSIT -> email(o, EmailTemplate.ORDER_IN_TRANSIT, "Your order #" + o.getId() + " is on its way",
                    "Your " + item(o) + " is in transit.");
            case DELIVERED -> email(o, EmailTemplate.ORDER_DELIVERED, "Your order #" + o.getId() + " has been delivered",
                    "Your " + item(o) + " has been delivered. Enjoy!");
            default -> throw new IllegalArgumentException("No delivery email for " + stage);
        };
    }

    public EmailNotification lost(Order o) {
        return email(o, EmailTemplate.ORDER_LOST, "Your order #" + o.getId() + " was lost in transit",
                "We're sorry: your " + item(o) + " was lost by the delivery company. Your order has been closed; "
                        + "please contact us about a refund or replacement.");
    }

    public EmailNotification refundPending(Order o) {
        return email(o, EmailTemplate.REFUND_PENDING, "Refund for order #" + o.getId() + " is pending",
                "We could not complete your refund of " + money(o) + " right now. We will keep retrying and email you "
                        + "once it has gone through.");
    }

    public EmailNotification refunded(Order o) {
        return email(o, EmailTemplate.REFUNDED, "Refund for order #" + o.getId() + " completed",
                "Your refund of " + money(o) + " for order #" + o.getId() + " has been completed.");
    }

    private static EmailNotification email(Order o, EmailTemplate template, String subject, String body) {
        return new EmailNotification(o.getId(), o.getUser().getEmail(), template, subject, body);
    }

    private static String item(Order o) {
        return o.getProduct().getName() + " x" + o.getQuantity();
    }

    private static String money(Order o) {
        return "$" + o.getTotalAmount();
    }
}
