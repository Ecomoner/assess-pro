# Этап сборки (build stage)
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /app
COPY pom.xml .
COPY src ./src
# Сборка приложения без тестов (чтобы не тратить время)
RUN mvn clean package -DskipTests

# Этап выполнения (runtime stage)
FROM eclipse-temurin:21-jre
WORKDIR /app
# Копируем jar из сборщика
COPY --from=builder /app/target/assess-pro-0.0.1-SNAPSHOT.jar app.jar
# Порты: 8080 — приложение, 8081 — actuator/метрики.
# 8081 наружу НЕ публикуется (см. docker-compose.yml): к нему обращается
# только Prometheus изнутри сети assesspro-net.
EXPOSE 8080 8081
# Точка входа: активируем профиль prod и передаём переменные окружения
ENTRYPOINT ["java", "-jar", "app.jar"]