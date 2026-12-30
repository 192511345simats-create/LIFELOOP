# Stage 1: Build React + Vite frontend with Node 20 Alpine
FROM node:20-alpine AS frontend-builder
WORKDIR /frontend

COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci

COPY frontend/ ./
ENV VITE_API_BASE_URL=/api
RUN npm run build

# Stage 2: Build Spring Boot 3 backend fat JAR with Maven 3.9.9 + JDK 21
FROM maven:3.9.9-eclipse-temurin-21 AS backend-builder
WORKDIR /backend

COPY backend/pom.xml ./
RUN mvn dependency:go-offline -B

COPY backend/src ./src
RUN mvn package -DskipTests -B

# Stage 3: Lean single-origin runtime (Java 21 JRE + Nginx + envsubst)
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends nginx gettext-base \
    && rm -rf /var/lib/apt/lists/* \
    && rm -f /etc/nginx/sites-enabled/default \
    && mkdir -p /app/storage/documents /etc/nginx/templates

COPY --from=frontend-builder /frontend/dist /usr/share/nginx/html
COPY --from=backend-builder /backend/target/lifeloop-backend-0.2.0.jar /app/app.jar
COPY deploy/nginx.conf.template /etc/nginx/templates/default.conf.template
COPY deploy/start.sh /app/start.sh

RUN sed -i 's/\r$//' /app/start.sh /etc/nginx/templates/default.conf.template \
    && chmod +x /app/start.sh

ENV STORAGE_ROOT=/app/storage/documents
EXPOSE 8080

ENTRYPOINT ["/app/start.sh"]
