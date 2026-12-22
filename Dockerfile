FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -ntp clean package
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN groupadd --system transit && useradd --system --gid transit transit
COPY --from=build /app/target/transitiq-1.0.0.jar app.jar
USER transit
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50.0 -XX:ActiveProcessorCount=2 -XX:+UseSerialGC"
EXPOSE 10000
ENTRYPOINT ["java","-jar","app.jar"]
