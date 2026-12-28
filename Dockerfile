FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle/wrapper/ ./gradle/wrapper/
COPY shared-entities/build.gradle ./shared-entities/
COPY shared-entities/src/main/ ./shared-entities/src/main/
COPY src/main/java/ ./src/main/java/
COPY src/main/resources/db/ ./src/main/resources/db/
COPY src/main/resources/application-dev.properties ./src/main/resources/
RUN chmod +x gradlew && ./gradlew --no-daemon bootJar \
    && cp build/libs/*.jar /workspace/app.jar \
    && jar tf /workspace/app.jar > /workspace/files \
    && grep -qx 'BOOT-INF/classes/application-dev.properties' /workspace/files \
    && ! grep -qx 'BOOT-INF/classes/application.properties' /workspace/files

FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
COPY --from=build --chown=10001:10001 /workspace/app.jar /app/app.jar
USER 10001:10001
ENV SPRING_PROFILES_ACTIVE=dev,kubernetes JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65.0"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
