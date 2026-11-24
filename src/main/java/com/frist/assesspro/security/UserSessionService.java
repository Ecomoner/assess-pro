package com.frist.assesspro.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Service;

/**
 * Принудительный выход пользователя из всех его сессий.
 *
 * Нужен при деактивации и смене роли: SecurityContext живёт в сессии, и без
 * явной инвалидации изменения прав вступают в силу только после повторного входа.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UserSessionService {

    private final SessionRegistry sessionRegistry;

    /**
     * Помечает все сессии пользователя как истёкшие. Сама запись сессии будет
     * удалена при следующем обращении (или по таймауту контейнера).
     */
    public void expireAllSessions(String username) {
        int expired = 0;
        for (Object principal : sessionRegistry.getAllPrincipals()) {
            String principalName = resolveUsername(principal);
            if (!username.equals(principalName)) {
                continue;
            }
            for (SessionInformation session : sessionRegistry.getAllSessions(principal, false)) {
                session.expireNow();
                expired++;
            }
        }

        if (expired > 0) {
            log.info("Завершены сессии пользователя {} ({} шт.)", username, expired);
        }
    }

    private String resolveUsername(Object principal) {
        if (principal instanceof org.springframework.security.core.userdetails.UserDetails details) {
            return details.getUsername();
        }
        return String.valueOf(principal);
    }
}