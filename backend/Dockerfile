# Build context is the repository root (index.html lives next to backend/ and is bundled into the jar).
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY backend/pom.xml backend/pom.xml
COPY backend/src backend/src
COPY index.html index.html
WORKDIR /src/backend
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/backend/target/queue-*.jar /app/app.jar
ENV SPRING_PROFILES_ACTIVE=develop \
    JAVA_TOOL_OPTIONS="-Xmx320m"
EXPOSE 8080
CMD ["java", "-jar", "/app/app.jar"]
