FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

COPY gradlew build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY backend/build.gradle.kts ./backend/build.gradle.kts
COPY backend/src ./backend/src

RUN printf '%s\n' \
    'rootProject.name = "sonora"' \
    'pluginManagement {' \
    '    repositories { google(); mavenCentral(); gradlePluginPortal() }' \
    '}' \
    'dependencyResolutionManagement {' \
    '    repositories { google(); mavenCentral() }' \
    '}' \
    'include(":backend")' \
    > settings.gradle.kts

RUN sed -i 's/\r$//' ./gradlew && chmod +x ./gradlew \
    && ./gradlew :backend:bootJar --no-daemon -x test

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

RUN useradd -r -u 10001 sonora && mkdir -p /data/media /data/covers && chown -R sonora:sonora /data
COPY --from=build /workspace/backend/build/libs/*.jar /app/sonora-backend.jar

USER sonora
EXPOSE 8080

ENV SONORA_MEDIA_DIR=/data/media
ENV SONORA_COVER_DIR=/data/covers
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/sonora-backend.jar"]
