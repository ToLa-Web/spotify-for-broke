FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY backend/build.gradle.kts ./backend/build.gradle.kts
COPY shared/core/build.gradle.kts ./shared/core/build.gradle.kts
COPY shared/ui/build.gradle.kts ./shared/ui/build.gradle.kts
COPY androidApp/build.gradle.kts ./androidApp/build.gradle.kts
COPY desktopApp/build.gradle.kts ./desktopApp/build.gradle.kts
COPY backend/src ./backend/src

RUN chmod +x ./gradlew && ./gradlew :backend:bootJar --no-daemon -x test

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

RUN useradd -r -u 10001 sonora && mkdir -p /data/media /data/covers && chown -R sonora:sonora /data
COPY --from=build /workspace/backend/build/libs/*.jar /app/sonora-backend.jar

USER sonora
EXPOSE 8080

ENV SONORA_MEDIA_DIR=/data/media
ENV SONORA_COVER_DIR=/data/covers
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/sonora-backend.jar"]
