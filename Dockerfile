FROM maven:3-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre
COPY --from=build /src/target/*.jar /app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "/app.jar"]
