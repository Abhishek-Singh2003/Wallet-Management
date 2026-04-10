# ─────────────────────────────────────────────
# Stage 1 — Build
# ─────────────────────────────────────────────
FROM maven:3.9.6-eclipse-temurin-17-alpine AS build

WORKDIR /build

# Copy dependency manifest first — Docker cache layer reused until pom.xml changes
COPY pom.xml .
RUN mvn dependency:go-offline -q

# Copy source and build the fat JAR (skip tests — run separately in CI)
COPY src ./src
RUN mvn package -DskipTests -q

# ─────────────────────────────────────────────
# Stage 2 — Runtime
# ─────────────────────────────────────────────
FROM eclipse-temurin:17-jre-alpine AS runtime

# Security: run as non-root
RUN addgroup -S wallet && adduser -S wallet -G wallet

WORKDIR /app

# Copy only the fat JAR from the build stage
COPY --from=build /build/target/wallet-service-*.jar app.jar

# Give ownership to the non-root user
RUN chown wallet:wallet app.jar

USER wallet

# Expose the application port (overridable via SERVER_PORT env var)
EXPOSE 8080

# JVM tuning for containers:
#   -XX:+UseContainerSupport          — respect cgroup CPU/memory limits
#   -XX:MaxRAMPercentage=75.0         — use 75% of container memory for heap
#   -XX:+ExitOnOutOfMemoryError       — fail fast instead of limping along
#   -Djava.security.egd=...           — faster startup (avoids /dev/random blocking)
ENTRYPOINT ["java", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-XX:+ExitOnOutOfMemoryError", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "-jar", "app.jar"]
