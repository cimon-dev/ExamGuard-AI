# syntax=docker/dockerfile:1

FROM maven:3.9.9-eclipse-temurin-21-alpine AS base
WORKDIR /app
COPY pom.xml .
COPY .mvn ./.mvn
COPY mvnw .

FROM base AS test
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B test-compile
CMD ["mvn", "-B", "test"]

FROM base AS build
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S appgroup && adduser -S appuser -G appgroup && apk add --no-cache curl
WORKDIR /app
COPY --from=build /app/target/examguard-api-*.jar app.jar
USER appuser
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=5 \
  CMD curl -fsS http://localhost:8080/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
