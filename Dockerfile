# One Dockerfile for all three components. Each component is a build target:
#
#   docker build --target aggregator      -t aggregator .
#   docker build --target mock-provider-a -t mock-provider-a .
#   docker build --target mock-provider-b -t mock-provider-b .
#
# compose.yaml uses these targets, so "docker compose up --build" is all that is normally needed.

# ---- sources: the project and a JDK with Maven. The "tests" service of compose.yaml runs here. ----
FROM maven:3.9-eclipse-temurin-17 AS sources
WORKDIR /workspace
COPY . .

# ---- build: compiles the three modules and builds the three runnable jars ----
FROM sources AS build
# The Maven repository is a build cache, not part of the image: later builds do not download again.
# Tests are not run here; "docker compose run --rm tests" runs them.
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp clean package -DskipTests

# ---- runtime: a JRE and an unprivileged user, shared by the three components ----
FROM eclipse-temurin:17-jre AS runtime
RUN useradd --system --uid 10001 --create-home app \
    && mkdir /data \
    && chown app:app /data
USER app
WORKDIR /home/app
ENTRYPOINT ["java", "-jar", "app.jar"]

# ---- aggregator: webhook, poller and read API on port 8080; SQLite file in the /data volume ----
FROM runtime AS aggregator
COPY --from=build --chown=app:app /workspace/aggregator/target/aggregator.jar app.jar
ENV AGGREGATOR_DATABASE_PATH=/data/aggregator.db
VOLUME /data
EXPOSE 8080

# ---- mock-provider-b: the polled provider on port 8081 ----
FROM runtime AS mock-provider-b
COPY --from=build --chown=app:app /workspace/mock-provider-b/target/mock-provider-b.jar app.jar
EXPOSE 8081

# ---- mock-provider-a: the push generator; plays one scenario and exits ----
FROM runtime AS mock-provider-a
COPY --from=build --chown=app:app /workspace/mock-provider-a/target/mock-provider-a.jar app.jar
