package com.frist.assesspro.component;

import com.frist.assesspro.entity.User;
import com.frist.assesspro.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;


@Component
@RequiredArgsConstructor
@Slf4j
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Override
    public void run(String... args) {
        log.info("Инициализация начальных данных...");
        // Демо-учётки создаются во всех профилях по решению команды.
        // Предупреждение нужно, чтобы пароль по умолчанию не попал в prod незаметно.
        log.warn("Создаются демонстрационные учётные записи с паролями по умолчанию "
                + "(admin/tester/creator). Для продуктивного контура это недопустимо: "
                + "смените пароли сразу после первого запуска.");
        // Создаем администратора, если его нет
        if (!userRepository.existsByUsername("admin")) {
            User admin = new User();
            admin.setUsername("admin");
            admin.setPassword(passwordEncoder.encode("admin123!"));
            admin.setRole(User.Roles.ADMIN);
            admin.setFirstName("Главный");
            admin.setLastName("Администратор");
            admin.setMiddleName("Системы");
            admin.setIsProfileComplete(true);
            admin.setIsActive(true);

            userRepository.save(admin);

            log.info("Администратор создан в системе");
        } else {
            log.info("Администратор уже существует в системе");
        }

        // Создаем тестового пользователя, если его нет
        if (!userRepository.existsByUsername("tester")) {
            User tester = new User();
            tester.setUsername("tester");
            tester.setPassword(passwordEncoder.encode("tester123"));
            tester.setRole(User.Roles.TESTER);
            tester.setCreatedAt(LocalDateTime.now(clock));
            tester.setIsActive(true);

            userRepository.save(tester);
            log.info("Создан тестировщик");
        }
        // Создаем тестового создателя,если его нет
        if (!userRepository.existsByUsername("creator")) {
            User creator = new User();
            creator.setUsername("creator");
            creator.setPassword(passwordEncoder.encode("creator123"));
            creator.setRole(User.Roles.CREATOR);
            creator.setCreatedAt(LocalDateTime.now());
            creator.setIsActive(true);

            userRepository.save(creator);
            log.info("Создан создатель");
        }

        // Проверяем количество пользователей
        long userCount = userRepository.count();
        long creatorCount = userRepository.countByRole(User.Roles.CREATOR);
        long testerCount = userRepository.countByRole(User.Roles.TESTER);

        log.info("Инициализация завершена. Пользователей в базе: {}", userCount);
        log.info("Создателей: {}, Тестировщиков: {}", creatorCount, testerCount);
    }
}
