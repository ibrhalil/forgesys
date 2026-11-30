# =======================================================
# Stage 1: Build the Frontend (React + TypeScript + Vite)
# =======================================================
FROM node:24-alpine AS frontend-builder
WORKDIR /app/frontend

# Exact dependency tree from the committed lock (K-60); npm ci picks the musl
# native bindings recorded there for every platform.
COPY frontend/package.json frontend/package-lock.json frontend/.npmrc ./
RUN npm ci --no-audit --no-fund

# Copy code and build
COPY frontend/ ./
RUN npm run build

# =======================================================
# Stage 2: Build the Spring Boot Backend with Maven
# =======================================================
FROM eclipse-temurin:21-jdk-alpine AS backend-builder
WORKDIR /app

# Maven wrapper — same Maven version as local dev and CI (.mvn/wrapper)
COPY mvnw ./
COPY .mvn ./.mvn

# Copy root pom and module poms first to cache dependencies
COPY pom.xml ./
COPY common/pom.xml ./common/
COPY persistence/pom.xml ./persistence/
COPY backend/pom.xml ./backend/
COPY frontend/pom.xml ./frontend/

# Download dependencies (offline mode)
RUN ./mvnw dependency:go-offline -B

# Copy backend source code
COPY common/src ./common/src
COPY persistence/src ./persistence/src
COPY backend/src ./backend/src
# K-51: backend build injects mail templates from here into the jar classpath
COPY infra/templates ./infra/templates

# Copy the frontend built assets from Stage 1 into backend resources static folder
COPY --from=frontend-builder /app/frontend/dist ./backend/src/main/resources/static

# Build the final self-contained jar file
RUN ./mvnw clean package -pl backend -am -DskipTests -B

# Rename jar for consistent layer extraction naming
RUN cp backend/target/forgesys-backend.jar /app/application.jar

# Extract Spring Boot layers for efficient Docker layer caching
RUN java -Djarmode=tools -jar /app/application.jar extract --layers --destination /app/extracted

# =======================================================
# Stage 3: Minimal Java Runtime Environment
# =======================================================
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Create a non-root system user for security
# Fixed UID/GID 10001: infra/secrets (init-secrets) and infra/logs (init-data) are chowned to it.
RUN addgroup -S -g 10001 systemgroup && adduser -S -u 10001 -G systemgroup systemuser
USER systemuser

# Copy extracted layers — each COPY creates a separate Docker layer
# Order matters: least likely to change first (dependencies) → most likely last (application)
COPY --from=backend-builder /app/extracted/dependencies/ ./
COPY --from=backend-builder /app/extracted/spring-boot-loader/ ./
COPY --from=backend-builder /app/extracted/snapshot-dependencies/ ./
COPY --from=backend-builder /app/extracted/application/ ./

# Expose backend server port + management port (K-43: actuator/prometheus —
# the management port must be attached to an internal network by the orchestrator,
# never published directly; EXPOSE is documentation-only).
EXPOSE 8080 8081

# Configure Spring profile and run
ENV SPRING_PROFILES_ACTIVE=prod

# Health check — readiness on the management port (K-43): UP once the startup tenant passes
# are done and DB + Redis are reachable (application-prod.yaml readiness group, RISK-37)
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD wget -qO- http://localhost:8081/actuator/health/readiness || exit 1

# JVM container awareness: MaxRAMPercentage lets the JVM read container memory limits
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+UseG1GC", "-jar", "application.jar"]
