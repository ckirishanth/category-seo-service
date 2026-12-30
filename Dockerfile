# syntax=docker/dockerfile:1

# ============================================================
# Build stage
# ============================================================

FROM eclipse-temurin:25-jdk-noble AS builder

WORKDIR /workspace

# Copy Maven configuration first for better dependency caching.
COPY mvnw pom.xml ./
COPY .mvn/ .mvn/

RUN sed -i 's/\r$//' mvnw \
    && chmod +x mvnw

# Resolve dependencies before copying application sources.
# Fail the build if dependency resolution fails.
RUN ./mvnw -B --no-transfer-progress dependency:go-offline

# Copy production sources only.
# Tests are executed separately by the CI workflow.
COPY src/main/ src/main/

RUN ./mvnw -B --no-transfer-progress \
    -Dmaven.test.skip=true \
    clean package \
    && APP_JAR="$(find target -maxdepth 1 -type f -name '*.jar' \
        ! -name '*.original' \
        ! -name '*-sources.jar' \
        ! -name '*-javadoc.jar' | head -n 1)" \
    && test -n "${APP_JAR}" \
    && java -Djarmode=tools -jar "${APP_JAR}" \
        extract --layers --launcher --destination /workspace/extracted

# Download the AWS RDS global CA bundle in the builder stage so no extra download
# tooling or CA-fetch step runs inside the runtime image.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && curl -fsSL https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem \
        -o /workspace/aws-rds-global-bundle.pem \
    && test -s /workspace/aws-rds-global-bundle.pem \
    && grep -q 'BEGIN CERTIFICATE' /workspace/aws-rds-global-bundle.pem


# ============================================================
# Runtime stage
# ============================================================

FROM eclipse-temurin:25-jre-noble AS runtime

# Apply available security updates and install minimal curl
# for the container health check.
RUN apt-get update \
    && apt-get upgrade -y --no-install-recommends \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# AWS RDS global CA bundle for PostgreSQL sslmode=verify-full (leaves JVM cacerts untouched).
COPY --from=builder --chown=root:root \
    /workspace/aws-rds-global-bundle.pem /etc/ssl/certs/aws-rds-global-bundle.pem
RUN chmod 0444 /etc/ssl/certs/aws-rds-global-bundle.pem

# Dedicated non-root application identity.
RUN groupadd --system --gid 10001 appgroup \
    && useradd --system \
        --uid 10001 \
        --gid appgroup \
        --no-create-home \
        --shell /usr/sbin/nologin \
        appuser

WORKDIR /app

# Copy Spring Boot layers in least-frequently-changed order.
# Application files remain owned by root and are read-only
# to the application user.
COPY --from=builder --chown=root:appgroup \
    /workspace/extracted/dependencies/ ./

COPY --from=builder --chown=root:appgroup \
    /workspace/extracted/spring-boot-loader/ ./

COPY --from=builder --chown=root:appgroup \
    /workspace/extracted/snapshot-dependencies/ ./

COPY --from=builder --chown=root:appgroup \
    /workspace/extracted/application/ ./

# Run as a fixed numeric non-root UID/GID.
USER 10001:10001

EXPOSE 8080 8081

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

# Management/readiness endpoint runs on port 8081.
HEALTHCHECK --interval=30s \
    --timeout=5s \
    --start-period=45s \
    --retries=3 \
    CMD curl -fsS http://127.0.0.1:8081/actuator/health/readiness \
        > /dev/null || exit 1

ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS} org.springframework.boot.loader.launch.JarLauncher"]
