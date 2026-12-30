# Stage 1: Build Spring Boot fat JAR with Maven & JDK 21
FROM maven:3.9.9-eclipse-temurin-21 AS builder
WORKDIR /build

COPY pom.xml ./
RUN mvn dependency:go-offline -B

COPY src ./src
RUN mvn package -DskipTests -B

# Stage 2: Minimal Java 21 JRE runtime
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

# Optional OCR support (Tesseract + Poppler); degrades gracefully if disabled via OCR_ENABLED=false
RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr poppler-utils \
    && rm -rf /var/lib/apt/lists/*

# Non-root runtime user + writable default storage directory
RUN useradd -r -u 1001 -m lifeloop \
    && mkdir -p /app/storage/documents \
    && chown -R lifeloop:lifeloop /app

COPY --from=builder /build/target/lifeloop-backend-0.2.0.jar /app/app.jar
USER lifeloop

ENV STORAGE_ROOT=/app/storage/documents
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "java -XX:MaxRAMPercentage=75.0 -jar /app/app.jar"]
