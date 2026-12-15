package comp5348.store.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on the background jobs (payment, cancellation window, ...). Disabled in tests
 * ({@code store.scheduling.enabled=false}) so tests can drive the jobs step by step.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "store.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
