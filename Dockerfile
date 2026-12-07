# =============================================================================
# Stage 1: Build Frontend (React + TypeScript + Vite)
# =============================================================================
FROM node:20-alpine AS frontend-builder
WORKDIR /frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# =============================================================================
# Stage 2: Build Backend (Spring Boot + Java 21)
# =============================================================================
FROM maven:3.9-eclipse-temurin-21-alpine AS backend-builder
WORKDIR /app
COPY pom.xml ./
RUN mvn dependency:go-offline -B
COPY src ./src
RUN rm -rf src/main/resources/static/*
COPY --from=frontend-builder /frontend/dist ./src/main/resources/static
RUN mvn package -DskipTests -B

# =============================================================================
# Stage 3: Lightweight Runtime Image (JRE 21 Alpine)
# =============================================================================
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN apk add --no-cache curl tzdata
ENV TZ=Asia/Ho_Chi_Minh
COPY --from=backend-builder /app/target/clinic-management-*.jar /app/app.jar
EXPOSE 8080
ENV JAVA_OPTS="-Xms192m -Xmx384m -XX:+UseSerialGC"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
