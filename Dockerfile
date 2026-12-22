FROM node:24-alpine AS workbench
WORKDIR /ui
COPY frontend/package*.json ./
RUN npm ci --legacy-peer-deps --ignore-scripts --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
COPY --from=workbench /ui/dist src/main/resources/static/
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
COPY --from=build /app/target/project-pilot-*.jar /app.jar
USER 10001
ENTRYPOINT ["java","-jar","/app.jar"]
