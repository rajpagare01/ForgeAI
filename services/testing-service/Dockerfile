# ------------------------------------------------------------------------------
# Stage 1: Build Application Layer using Maven & Eclipse Temurin 21
# ------------------------------------------------------------------------------
FROM maven:3.9.6-eclipse-temurin-21-alpine AS builder
WORKDIR /workspace
ENV MAVEN_OPTS="-Djava.net.preferIPv4Stack=true -Djdk.tls.client.protocols=TLSv1.2"

# Cache dependencies by copying POM hierarchy first
COPY pom.xml .
COPY services/testing-service/pom.xml services/testing-service/
COPY services/identity-service/pom.xml services/identity-service/
COPY services/project-service/pom.xml services/project-service/
COPY services/source-control-service/pom.xml services/source-control-service/
COPY infrastructure/api-gateway/pom.xml infrastructure/api-gateway/

# Copy target module sources and compile without test phase/plugins; locked .m2 cache avoids parallel contention
COPY services/testing-service services/testing-service
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn -B -Pdocker -Dmaven.test.skip=true -DskipTests -Dmaven.resolver.transport=wagon -Dmaven.wagon.http.retryHandler.count=5 -Dmaven.wagon.httpconnectionManager.ttlSeconds=25 -Dhttp.keepAlive=false -Dmaven.wagon.http.pool=false package -pl services/testing-service -am

# ------------------------------------------------------------------------------
# Stage 2: Extract Spring Boot Layered JAR
# ------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine AS extractor
WORKDIR /extracted
COPY --from=builder /workspace/services/testing-service/target/*.jar app.jar
RUN java -Djarmode=layertools -jar app.jar extract

# ------------------------------------------------------------------------------
# Stage 3: Minimal Production JRE Runtime
# ------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

# Install curl for health probes and create unprivileged non-root user + persistent artifacts dir
RUN apk add --no-cache curl tzdata && \
    addgroup -g 1000 -S forgeai && \
    adduser -u 1000 -S forgeai -G forgeai && \
    mkdir -p /app/data/test-artifacts && \
    chown -R forgeai:forgeai /app/data

# Copy layers in order of change frequency
COPY --from=extractor --chown=forgeai:forgeai /extracted/dependencies/ ./
COPY --from=extractor --chown=forgeai:forgeai /extracted/spring-boot-loader/ ./
COPY --from=extractor --chown=forgeai:forgeai /extracted/snapshot-dependencies/ ./
COPY --from=extractor --chown=forgeai:forgeai /extracted/application/ ./

USER forgeai:forgeai

EXPOSE 8083

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
