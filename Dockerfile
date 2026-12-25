FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
# runs all tests; the image is not built if one fails
RUN mvn -B -q package

FROM eclipse-temurin:21-jre
COPY --from=build /app/target/autohelp-backend-0.1.0.jar /app.jar
USER 1000
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app.jar"]
