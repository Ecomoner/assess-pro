# Этап сборки (build stage)
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /app
# Сначала только pom.xml: слой с зависимостями кэшируется между сборками.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline || true
COPY src ./src
# Тесты в образ не собираются: они требуют Mockito-агента и в контейнере
# не запускаются. Проверка кода выполняется отдельно в CI.
RUN mvn -B clean package -DskipTests

# Этап выполнения (runtime stage)
FROM eclipse-temurin:21-jre
WORKDIR /app

# Непривилегированный пользователь: контейнер не работает под root.
RUN groupadd -r app && useradd -r -g app app

COPY --from=builder /app/target/assess-pro-0.0.1-SNAPSHOT.jar app.jar
RUN chown -R app:app /app
USER app

# Порт задаёт платформа (обычно 3000), по умолчанию 8080.
# 8081 — actuator: наружу не публикуется, используется только внутри сети.
ENV PORT=8080
EXPOSE 8080 8081

# JVM учитывает лимиты контейнера и не резервирует память сверх меры.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/./urandom"

# Проверка живости: приложение отвечает на /login.
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${PORT}/login" >/dev/null 2>&1 || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Dserver.port=${PORT} -jar app.jar"]
