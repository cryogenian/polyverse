FROM eclipse-temurin:27-jdk AS build
WORKDIR /workspace

COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle/ gradle/
COPY src/ src/
RUN --mount=type=cache,target=/root/.gradle sh ./gradlew --no-daemon bootJar

FROM eclipse-temurin:27-jre
WORKDIR /app
COPY --from=build /workspace/build/libs/world.jar world.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "world.jar"]
