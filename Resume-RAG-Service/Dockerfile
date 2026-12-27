# ============================================================
# Build Stage
# ============================================================
FROM eclipse-temurin:21-jdk AS builder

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
# Runtime Stage
# ============================================================
FROM eclipse-temurin:21-jre

WORKDIR /app

COPY --from=builder /app/extracted /app/extracted

# Generate an AppCDS archive using inline dummy CLI overrides only (never stored in ENV).
RUN set -eux; \
    java -XX:TieredStopAtLevel=1 \
         -XX:ArchiveClassesAtExit=/app/extracted/application.jsa \
         -Dspring.context.exit=onRefresh \
         -jar /app/extracted/app.jar \
         --spring.profiles.active=prod \
         --DB_URL=jdbc:postgresql://localhost:5432/dummy \
         --DB_USERNAME=dummy \
         --DB_PASSWORD=dummy \
         --GROQ_API_KEY=dummy \
         --GEMINI_API_KEY=dummy \
         --SUPABASE_URL=https://dummy.supabase.co \
         --SUPABASE_SERVICE_KEY=dummy \
         --spring.jpa.hibernate.ddl-auto=none \
         --spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
         --spring.jpa.properties.jakarta.persistence.database-product-name=PostgreSQL \
         --spring.jpa.properties.jakarta.persistence.database-major-version=17 \
         --spring.ai.vectorstore.pgvector.initialize-schema=false \
         --spring.datasource.hikari.initialization-fail-timeout=-1 \
         --spring.datasource.hikari.minimum-idle=0 \
         --spring.datasource.hikari.connection-timeout=1000 \
         --talentprep.billing.usage-reporting-enabled=false \
         --server.port=0; \
    test -s /app/extracted/application.jsa

# 60% heap cap leaves non-heap headroom on 512MB Render containers;
# preferIPv4Stack avoids ENETUNREACH on IPv4-only Docker bridges for dual-stack DB hosts.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=60.0 -Djava.net.preferIPv4Stack=true"
ENV JVM_STARTUP_OPTS="-XX:TieredStopAtLevel=1"

EXPOSE 8080

# exec promotes java to PID 1 for graceful SIGTERM shutdown; supports Render PORT.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS $JVM_STARTUP_OPTS -XX:SharedArchiveFile=/app/extracted/application.jsa -jar /app/extracted/app.jar --server.port=${PORT:-8080}"]
