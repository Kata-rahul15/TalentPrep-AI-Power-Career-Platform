# ============================================================
# Build Stage
# ============================================================
FROM eclipse-temurin:17-jdk AS builder

WORKDIR /app

# Copy Maven wrapper and dependency configuration first to reuse cached layers.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN chmod +x mvnw

RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -DskipTests dependency:go-offline

COPY src/ src/

# Package and extract inside the builder stage so app.jar never enters a runtime layer.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -Dmaven.test.skip=true package \
    && set -eux \
    && JAR="$(find target -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar' | head -n 1)" \
    && test -n "$JAR" \
    && cp "$JAR" /app/app.jar \
    && java -Djarmode=tools -jar /app/app.jar extract --destination /app/extracted \
    && rm -f /app/app.jar


# ============================================================
# Runtime Stage (JRE instead of full JDK)
# ============================================================
FROM eclipse-temurin:17-jre-jammy

WORKDIR /app

COPY --from=builder /app/extracted /app/extracted

# Generate an AppCDS archive using inline dummy CLI overrides only (never stored in ENV).
RUN set -eux; \
    java -XX:TieredStopAtLevel=1 \
         -XX:ArchiveClassesAtExit=/app/extracted/application.jsa \
         -Dspring.context.exit=onRefresh \
         -jar /app/extracted/app.jar \
         --db_url=jdbc:postgresql://localhost:5432/dummy \
         --db_username=dummy \
         --db_password=dummy \
         --redis_host=localhost \
         --redis_port=6379 \
         --redis_username=dummy \
         --redis_password=dummy \
         --jwt_secret_key=0123456789abcdef0123456789abcdef \
         --github_client_id=dummy \
         --github_client_secret=dummy \
         --google_client_id=dummy \
         --google_client_secret=dummy \
         --baseUrl=http://localhost:8080/api/auth \
         --spring.jpa.hibernate.ddl-auto=none \
         --spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
         --spring.jpa.properties.jakarta.persistence.database-product-name=PostgreSQL \
         --spring.jpa.properties.jakarta.persistence.database-major-version=17 \
         --spring.datasource.hikari.initialization-fail-timeout=-1 \
         --spring.datasource.hikari.minimum-idle=0 \
         --spring.datasource.hikari.connection-timeout=1000 \
         --auth.admin-bootstrap.enabled=false \
         --brevo.api-key=dummy \
         --server.port=0; \
    test -s /app/extracted/application.jsa

# Container-aware JVM memory cap leaving non-heap headroom on 512MB containers.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=65.0"
ENV JVM_STARTUP_OPTS="-XX:TieredStopAtLevel=1"

EXPOSE 8081

# exec promotes java to PID 1 for graceful SIGTERM shutdown; supports Render PORT.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS $JVM_STARTUP_OPTS -XX:SharedArchiveFile=/app/extracted/application.jsa -jar /app/extracted/app.jar --server.port=${PORT:-8081}"]
