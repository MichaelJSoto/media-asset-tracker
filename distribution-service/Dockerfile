# Programmer: Michael Soto
# Date: 2026-12-04
# Version: 0.6.0
# Intent: Build distribution-service into a small container image that runs the same way
#         on a laptop, in CI and on a server.
# Decision: Same shape as asset-api's image, so both services build and run alike. Two
#           stages: the full JDK and Maven build the jar (Kotlin compiles inside Maven, so
#           nothing extra is needed), and only the Java runtime ships. The jar is split
#           into Spring Boot's layers so a code change only rebuilds the small top layer.
#           The app runs as a non-root user.
#           Docker checks the readiness probe, not overall health: readiness covers what
#           the service needs to do its work, while overall health can turn DOWN for an
#           alert (such as stuck events) that a restart would not fix. Logs are written
#           as one JSON object per line (Elastic Common Schema), so a log system can
#           search them by field; a local Maven run keeps the plain, readable format.

# ---- Stage 1: build the jar ------------------------------------------------------
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /workspace

# Download dependencies on their own first, so this slow step is cached until pom.xml changes.
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -B -ntp dependency:go-offline

# Tests need Docker for Kafka and PostgreSQL and run in CI, so the image build skips them.
COPY src src
RUN ./mvnw -B -ntp -DskipTests package \
    && java -Djarmode=tools -jar target/distribution-service-*.jar extract --layers --launcher --destination extracted

# ---- Stage 2: run it -------------------------------------------------------------
FROM eclipse-temurin:21-jre-noble
WORKDIR /app

# A dedicated user with no login shell, so the app never runs as root.
RUN groupadd --system app && useradd --system --gid app --no-create-home --shell /usr/sbin/nologin app

# Layers go in from least to most often changed, so Docker reuses the cached ones.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER app
EXPOSE 8081

# Let the JVM size its heap from the container's memory limit instead of the host's.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"

# Write logs as structured JSON lines.
ENV LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs

# Healthy only when the readiness probe passes, which includes the database check.
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=5 \
    CMD curl -fsS http://localhost:8081/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
