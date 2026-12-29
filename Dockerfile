FROM eclipse-temurin:21-jdk-jammy AS build
COPY Lamps.java /
RUN javac /Lamps.java

FROM build AS junit
ADD https://repo.maven.apache.org/maven2/org/junit/platform/junit-platform-console-standalone/1.11.4/junit-platform-console-standalone-1.11.4.jar /junit.jar
COPY LampsTest.java /
RUN javac -cp /:/junit.jar /LampsTest.java
ENTRYPOINT ["java", "-jar", "/junit.jar", "execute", "--class-path", "/", "--select-class", "LampsTest", "--fail-if-no-tests"]

FROM node:24-bookworm-slim AS ui
WORKDIR /app/frontend
COPY frontend/package.json frontend/pnpm*.yaml ./
RUN corepack enable && pnpm install --frozen-lockfile
COPY frontend/ ./
RUN pnpm run build

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends python3-pip && pip3 install --no-cache-dir tinytuya==1.17.2 && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /Lamps*.class ./
COPY bulb.py .
COPY --from=ui /app/index.html .
USER 10001
ENTRYPOINT ["java","Lamps"]
