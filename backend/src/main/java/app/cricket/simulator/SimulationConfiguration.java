package app.cricket.simulator;

import java.time.Clock;
import java.util.random.RandomGenerator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
class SimulationConfiguration {
    @Bean
    Clock clock() { return Clock.systemUTC(); }

    @Bean
    RandomGenerator generator() { return new java.util.Random(); }
}
