# syntax=docker/dockerfile:1
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace

# Route Maven Central through Google's public GCS mirror during image builds
# to avoid HTTP 429 rate limits on shared CI/PaaS egress IPs (e.g., Render).
RUN mkdir -p /root/.m2 && printf '%s\n' \
    '<settings>' \
    '  <mirrors>' \
    '    <mirror>' \
    '      <id>google-maven-central</id>' \
    '      <name>Google Maven Central Mirror</name>' \
    '      <url>https://maven-central.storage-download.googleapis.com/maven2/</url>' \
    '      <mirrorOf>central</mirrorOf>' \
    '    </mirror>' \
    '  </mirrors>' \
    '</settings>' > /root/.m2/settings.xml

COPY pom.xml ./
RUN mvn -B -s /root/.m2/settings.xml dependency:go-offline

COPY src/ src/
RUN mvn -B -s /root/.m2/settings.xml -DskipTests package \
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
