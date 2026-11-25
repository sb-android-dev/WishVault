# WishVault backend image. Built by .github/workflows/backend.yml; context is this folder.

# --- Build: fat JAR with the project's Gradle wrapper and JDK 21 ---
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src

# Dependencies first, so this layer is cached until the build files change.
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew --no-daemon --quiet dependencies > /dev/null

COPY src ./src
# Tests run in CI before the image is built; skip them here.
RUN ./gradlew --no-daemon buildFatJar -x test

# --- Run: small JRE, non-root ---
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S wishvault && adduser -S wishvault -G wishvault
WORKDIR /app
COPY --from=build /src/build/libs/wishvault-backend.jar app.jar

ARG APP_VERSION=dev
ENV APP_VERSION=${APP_VERSION} \
    PORT=8080
EXPOSE 8080
USER wishvault

# Sized for small free-tier instances (512 MB): serial GC, heap capped at 60% of the container's
# memory, and exit on OOM so the platform restarts the instance instead of leaving it wedged.
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-XX:MaxRAMPercentage=60", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
