# syntax=docker/dockerfile:1

# Stage 1: Build FlowNexus Spring Boot API
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /workspace

COPY apps/api/pom.xml ./apps/api/pom.xml
RUN mvn -f apps/api/pom.xml -B -q dependency:go-offline

COPY apps/api/src ./apps/api/src
RUN mvn -f apps/api/pom.xml -B -DskipTests package

# Stage 2: Minimal JRE runtime for Render / production
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S appgroup && adduser -S appuser -G appgroup

COPY --from=builder /workspace/apps/api/target/flow-nexus-api-*.jar /app/app.jar
RUN chown -R appuser:appgroup /app

USER appuser

ENV PORT=8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${PORT}/actuator/health" || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
