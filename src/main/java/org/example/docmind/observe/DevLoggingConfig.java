package org.example.docmind.observe;

import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Phase 14: in profile "dev" only, log every prompt and answer (SimpleLoggerAdvisor, at DEBUG).
 * Off by default: prompts can contain personal data, and logs are kept and shared.
 * Start with: ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
 */
@Configuration(proxyBeanMethods = false)
@Profile("dev")
public class DevLoggingConfig {

    @Bean
    SimpleLoggerAdvisor simpleLoggerAdvisor() {
        return new SimpleLoggerAdvisor();
    }
}
