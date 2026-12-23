package org.example.docmind.guard;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Registers the per-session rate limit for all /api/ endpoints. */
@Configuration(proxyBeanMethods = false)
public class GuardWebConfig implements WebMvcConfigurer {

    private final SessionRateLimiter sessionRateLimiter;

    public GuardWebConfig(SessionRateLimiter sessionRateLimiter) {
        this.sessionRateLimiter = sessionRateLimiter;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(sessionRateLimiter).addPathPatterns("/api/**");
    }
}
