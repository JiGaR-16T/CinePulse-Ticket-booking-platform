# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B dependency:go-offline

COPY src/ src/
RUN ./mvnw -B -DskipTests package \
    && mkdir -p /workspace/extracted \
    && java -Djarmode=tools -jar target/cinepulse-backend-*.jar extract --layers --destination /workspace/extracted

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN apk add --no-cache wget fontconfig ttf-dejavu \
    && addgroup -S cinepulse \
    && adduser -S cinepulse -G cinepulse

WORKDIR /app
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
COPY docker-entrypoint.sh ./docker-entrypoint.sh

RUN sed -i 's/\r$//' ./docker-entrypoint.sh && chmod +x ./docker-entrypoint.sh && chown -R cinepulse:cinepulse /app
USER cinepulse

EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70.0 -XX:+UseG1GC"

HEALTHCHECK --interval=10s --timeout=3s --start-period=45s --retries=6 \
  CMD wget -qO- http://127.0.0.1:${PORT:-8080}/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["./docker-entrypoint.sh"]
