# Build stage: compiles the jar (dependencies are cached as their own layer)
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml ./
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

# Run stage: small JRE-only image
FROM eclipse-temurin:21-jre
# Fonts for server-side text-on-image rendering (Java2D needs real fonts;
# Noto covers Devanagari/Hindi and most other scripts).
RUN apt-get update \
    && apt-get install -y --no-install-recommends fontconfig fonts-dejavu-core fonts-noto-core \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
