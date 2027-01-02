# All of FamTree in one container: web app, API, Neo4j, MongoDB and a mail
# catcher. For trying it out and for small installs; `compose.yaml` remains the
# setup for development.
#
#   docker build -f docker/all-in-one/Dockerfile -t famtree .
#   docker run -d --name famtree -p 8080:8080 -p 8025:8025 -v famtree-data:/data famtree

# ---- web app -----------------------------------------------------------
FROM node:22-bookworm-slim AS web
RUN apt-get update && apt-get install -y --no-install-recommends git ca-certificates
WORKDIR /web
# The redesign is not in the famtree-fe repository yet, so it is applied on top
# of the commit it was written against. Once it is merged, delete web.patch and
# point WEB_COMMIT at the merged commit.
ARG WEB_COMMIT=91ddc68
COPY docker/all-in-one/web.patc[h] /tmp/
RUN git clone -q https://github.com/devshvms/famtree-fe . \
 && git checkout -q "$WEB_COMMIT" \
 && if [ -f /tmp/web.patch ]; then git apply /tmp/web.patch; fi
RUN npm ci --no-audit --no-fund && npm run build

# ---- API ---------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-17 AS api
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

# ---- programs copied from their official images ------------------------
FROM neo4j:5-community AS neo4j
FROM eclipse-temurin:17-jre-jammy AS java
FROM caddy:2 AS caddy
FROM axllent/mailpit:latest AS mailpit

# ---- the container -----------------------------------------------------
# MongoDB is the one part with native dependencies, so its image is the base.
FROM mongo:7-jammy
ENV JAVA_HOME=/opt/java PATH=/opt/java/bin:/opt/neo4j/bin:$PATH NEO4J_HOME=/opt/neo4j HOME=/home/famtree
COPY --from=java /opt/java/openjdk /opt/java
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
RUN groupadd --gid 10001 famtree \
 && useradd --uid 10001 --gid famtree --create-home famtree \
 && mkdir -p /data /app && chown famtree:famtree /data
COPY --from=neo4j --chown=famtree:famtree /var/lib/neo4j /opt/neo4j
COPY --from=caddy /usr/bin/caddy /usr/local/bin/caddy
COPY --from=mailpit /mailpit /usr/local/bin/mailpit
COPY --from=web /web/dist /app/web
COPY --from=api /build/target/*.jar /app/api.jar
COPY src/main/resources/init/Countries /app/Countries
COPY docker/neo4j-init/seed.sh docker/all-in-one/start.sh /app/
COPY docker/all-in-one/Caddyfile /app/Caddyfile
COPY --chown=famtree:famtree docker/all-in-one/neo4j.conf /opt/neo4j/conf/neo4j.conf

USER famtree
VOLUME /data
# 8080: the app. 8025: the mail catcher, which shows every PIN and sign-in code.
EXPOSE 8080 8025
HEALTHCHECK --interval=10s --timeout=5s --start-period=120s --retries=6 \
  CMD curl -fsS http://localhost:8080/healthz | grep -q '"UP"'
# The mongo image has its own entrypoint, which must not run here
ENTRYPOINT ["/bin/bash", "/app/start.sh"]
CMD []
