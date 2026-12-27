# ============================================================
# Build Stage
# ============================================================
FROM eclipse-temurin:17-jdk AS builder

WORKDIR /app

# Copy Maven wrapper and dependency configuration first so Docker
# reuses dependency layers when only source code changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN chmod +x mvnw

# Cache Maven dependencies across Docker builds without bloating the image.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -DskipTests dependency:go-offline

# Copy application source code.
COPY src/ src/

# Build the Spring Boot executable JAR, extract it inside the builder stage
# (avoiding a trapped duplicate app.jar layer in the runtime image).
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -Dmaven.test.skip=true package \
    && set -eux \
    && JAR="$(find target -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar' | head -n 1)" \
    && test -n "$JAR" \
    && cp "$JAR" /app/app.jar \
    && java -Djarmode=tools -jar /app/app.jar extract --destination /app/extracted \
    && rm -f /app/app.jar


# ============================================================
# Runtime Stage
# ============================================================
FROM eclipse-temurin:17-jre-jammy

WORKDIR /app

# Copy only the extracted application (no nested ZIP, no dead app.jar layer).
COPY --from=builder /app/extracted /app/extracted

# Generate an AppCDS archive matching this exact runtime JRE binary.
RUN set -eux; \
    java -XX:TieredStopAtLevel=1 \
         -XX:ArchiveClassesAtExit=/app/extracted/application.jsa \
         -Dspring.context.exit=onRefresh \
         -jar /app/extracted/app.jar \
         --spring.flyway.enabled=false \
         --spring.jpa.hibernate.ddl-auto=none \
         --spring.datasource.hikari.initialization-fail-timeout=-1 \
         --spring.datasource.hikari.minimum-idle=0 \
         --spring.datasource.hikari.connection-timeout=1000 \
         --talentprep.jobs.enabled=false \
         --server.port=0; \
    test -s /app/extracted/application.jsa

# Container-aware JVM memory cap and startup JIT tuning.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
ENV JVM_STARTUP_OPTS="-XX:TieredStopAtLevel=1"

EXPOSE 8084

# exec promotes java to PID 1 for graceful SIGTERM shutdown; supports Render PORT.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS $JVM_STARTUP_OPTS -XX:SharedArchiveFile=/app/extracted/application.jsa -jar /app/extracted/app.jar --server.port=${PORT:-8084}"]
