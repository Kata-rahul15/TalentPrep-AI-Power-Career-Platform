
# syntax=docker/dockerfile:1

# ============================================================
# Build Stage
# ============================================================
FROM eclipse-temurin:17-jdk AS builder

WORKDIR /app

# Copy Maven wrapper and dependency configuration first.
# This allows Docker to reuse dependency layers when source changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN chmod +x mvnw

# Cache Maven dependencies across Docker builds.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -DskipTests dependency:go-offline

# Copy application source code.
COPY src/ src/

# Build the Spring Boot executable JAR.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -Dmaven.test.skip=true package

# Select the executable JAR and copy it to a stable path.
RUN set -eux; \
    JAR="$(find target -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar' | head -n 1)"; \
    test -n "$JAR"; \
    cp "$JAR" /app/app.jar


# ============================================================
# Runtime Stage
# ============================================================
FROM eclipse-temurin:17-jre-jammy

WORKDIR /app

# Copy only the application JAR.
COPY --from=builder /app/app.jar ./app.jar

# JVM memory configuration.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

EXPOSE 8084

# Support Render's PORT environment variable and local port 8084.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar --server.port=${PORT:-8084}"]

# # Build stage
# FROM eclipse-temurin:17-jdk AS builder
#
# WORKDIR /app
#
# COPY .mvn/ .mvn/
# COPY mvnw pom.xml ./
#
# RUN chmod +x mvnw
#
# RUN ./mvnw -B -DskipTests dependency:go-offline
#
# COPY src/ src/
#
# RUN ./mvnw -B -Dmaven.test.skip=true package
#
# RUN set -eux; \
#     JAR="$(find target -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar' | head -n 1)"; \
#     test -n "$JAR"; \
#     cp "$JAR" /app/app.jar
#
# # Runtime stage
# FROM eclipse-temurin:17-jre
#
# WORKDIR /app
#
# COPY --from=builder /app/app.jar ./app.jar
#
# EXPOSE 8084
#
# ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
#
# ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar --server.port=${PORT:-8084}"]
