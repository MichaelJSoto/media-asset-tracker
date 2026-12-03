# Programmer: Michael Soto
# Date: 2026-12-03
# Version: 0.3.0
# Intent: Build asset-api into a small container image that runs the same way on a
#         laptop, in CI and on a server.
# Decision: Two stages. The first stage has the full JDK and Maven and builds the jar;
#           the second stage has only the Java runtime, so build tools never ship. The
#           jar is split into Spring Boot's layers (dependencies first, our code last),
#           so a code change only rebuilds the small top layer. The app runs as a
#           non-root user, and Docker checks the health endpoint to know it is ready.

# ---- Stage 1: build the jar ------------------------------------------------------
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /workspace

# Copy the Maven wrapper and pom first and download dependencies on their own, so this
# slow step is cached and only reruns when pom.xml changes.
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -B -ntp dependency:go-offline

# Then copy the source and package it. Tests run in CI against a real database, so the
# image build skips them instead of needing PostgreSQL inside Docker.
COPY src src
RUN ./mvnw -B -ntp -DskipTests package \
    && java -Djarmode=tools -jar target/asset-api-*.jar extract --layers --launcher --destination extracted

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
EXPOSE 8080

# Let the JVM size its heap from the container's memory limit instead of the host's.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"

# Healthy only when the app is up and its database check passes.
HEALTHCHECK --interval=10s --timeout=3s --start-period=40s --retries=5 \
    CMD curl -fsS http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
