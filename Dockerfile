# Builds one backend service:
#   docker build --build-arg SERVICE=identity-service -t dawnrise/identity-service .
FROM eclipse-temurin:21-jdk AS build
ARG SERVICE
WORKDIR /workspace
COPY services/${SERVICE}/.mvn .mvn
COPY services/${SERVICE}/mvnw services/${SERVICE}/pom.xml ./
RUN ./mvnw -q -B dependency:go-offline
COPY services/${SERVICE}/src src
RUN ./mvnw -q -B -DskipTests package && cp target/*-SNAPSHOT.jar /workspace/app.jar

FROM eclipse-temurin:21-jre
ARG SERVICE_PORT=8080
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl fontconfig \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --no-create-home dawnrise
WORKDIR /app
COPY --from=build /workspace/app.jar app.jar
USER 10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError" \
    SERVICE_PORT=${SERVICE_PORT}
EXPOSE ${SERVICE_PORT}
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
    CMD curl --fail --silent "http://localhost:${SERVICE_PORT}/actuator/health" || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
