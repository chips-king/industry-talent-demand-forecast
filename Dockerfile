# syntax=docker/dockerfile:1

ARG SERVICE_MODULE=gateway-service
ARG APP_PORT=8080

FROM maven:3.9.9-eclipse-temurin-17-noble AS builder

ARG SERVICE_MODULE

WORKDIR /workspace/backend

# Copy aggregator and all module POMs first to maximize Docker layer caching
COPY backend/pom.xml ./pom.xml
COPY backend/gateway-service/pom.xml ./gateway-service/pom.xml
COPY backend/user-service/pom.xml ./user-service/pom.xml
COPY backend/ai-service/pom.xml ./ai-service/pom.xml
COPY backend/data-service/pom.xml ./data-service/pom.xml
COPY backend/curriculum-service/pom.xml ./curriculum-service/pom.xml

# Validate target runnable module and pre-resolve Maven plugins and runtime dependencies
RUN --mount=type=cache,target=/root/.m2/repository \
    set -eu; \
    case "${SERVICE_MODULE}" in \
      gateway-service|user-service|ai-service|data-service|curriculum-service) ;; \
      *) echo "Unsupported SERVICE_MODULE: ${SERVICE_MODULE} (expected one of: gateway-service, user-service, ai-service, data-service, curriculum-service)" >&2; exit 1 ;; \
    esac; \
    mvn -B -ntp -pl "${SERVICE_MODULE}" -am dependency:resolve-plugins dependency:resolve -DincludeScope=runtime

# Copy only the selected module's main sources for cross-module cache isolation
COPY backend/${SERVICE_MODULE}/src/main ./${SERVICE_MODULE}/src/main

# Package the Spring Boot executable JAR and verify a single repackaged archive is produced
RUN --mount=type=cache,target=/root/.m2/repository \
    set -eu; \
    mvn -B -ntp -pl "${SERVICE_MODULE}" -am -Dmaven.test.skip=true package; \
    set -- "${SERVICE_MODULE}"/target/*.jar; \
    if [ "$#" -ne 1 ] || [ ! -f "$1" ]; then \
      echo "Expected exactly one executable JAR in ${SERVICE_MODULE}/target, found: $*" >&2; \
      exit 1; \
    fi; \
    jar tf "$1" | grep -E '^BOOT-INF/classes/' >/dev/null; \
    mkdir -p /workspace/out; \
    cp "$1" /workspace/out/app.jar


FROM eclipse-temurin:17.0.16_8-jre-noble AS runtime

ARG SERVICE_MODULE
ARG APP_PORT

LABEL org.opencontainers.image.title="${SERVICE_MODULE}" \
      org.opencontainers.image.description="Production runtime image for Java 17 Spring Boot service"

# Create non-root user (UID/GID 10001 avoids Ubuntu 24.04 default UID 1000 collision)
# Provide writable /home/app for Nacos/RocketMQ client cache/logs and /app/storage for local file storage
RUN set -eu; \
    groupadd --gid 10001 --system app; \
    useradd --uid 10001 --gid 10001 --system --home-dir /home/app --no-create-home --shell /usr/sbin/nologin app; \
    mkdir -p /app /app/storage /home/app; \
    chown root:root /app; \
    chmod 0755 /app; \
    chown app:app /app/storage /home/app; \
    chmod 0750 /app/storage /home/app

WORKDIR /app

COPY --from=builder --chown=0:10001 --chmod=0440 /workspace/out/app.jar /app/app.jar

ENV HOME=/home/app \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

EXPOSE ${APP_PORT}

USER 10001:10001

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
