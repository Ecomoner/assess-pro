package com.frist.assesspro.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;

/**
 * Общий реестр сессий: нужен и фильтру Spring Security (maximumSessions),
 * и сервису, который принудительно завершает сессии при деактивации
 * пользователя или смене роли.
 */
@Configuration
public class SessionRegistryConfig {

    @Bean
    public SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }
}