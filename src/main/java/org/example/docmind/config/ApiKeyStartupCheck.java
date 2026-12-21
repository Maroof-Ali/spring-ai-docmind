package org.example.docmind.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * After startup, warns if the GEMINI_API_KEY environment variable is missing.
 * It only checks that a value exists. It never logs the key itself.
 */
@Component
public class ApiKeyStartupCheck {

    static final String KEY_NAME = "GEMINI_API_KEY";
    private static final Logger log = LoggerFactory.getLogger(ApiKeyStartupCheck.class);

    private final Environment environment;

    public ApiKeyStartupCheck(Environment environment) {
        this.environment = environment;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void checkApiKey() {
        if (isKeyMissing()) {
            log.warn("""
                    {} is not set. AI endpoints will fail.
                    Get a free key at https://aistudio.google.com/apikey, then run:
                      export {}=your-key
                    and restart the app.""", KEY_NAME, KEY_NAME);
        } else {
            log.info("{} is set.", KEY_NAME);
        }
    }

    boolean isKeyMissing() {
        String value = environment.getProperty(KEY_NAME);
        return value == null || value.isBlank();
    }
}
