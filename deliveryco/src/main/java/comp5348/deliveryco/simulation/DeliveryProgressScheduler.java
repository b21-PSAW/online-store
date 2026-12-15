package comp5348.deliveryco.simulation;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "deliveryco.simulation.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class DeliveryProgressScheduler {

    private final DeliveryProgressService progress;

    public DeliveryProgressScheduler(DeliveryProgressService progress) {
        this.progress = progress;
    }

    @Scheduled(fixedDelay = 1_000)
    public void checkDeliveries() {
        progress.processDueDeliveries();
    }
}
