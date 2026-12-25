FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml pom.xml
COPY src src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/target/queue-*.jar /app/app.jar
ENV SPRING_PROFILES_ACTIVE=develop \
    JAVA_TOOL_OPTIONS="-Xmx320m"
EXPOSE 8080
CMD ["java", "-jar", "/app/app.jar"]
