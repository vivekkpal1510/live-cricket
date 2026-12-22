FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B package -DskipTests

FROM eclipse-temurin:21-jre
COPY --from=build /app/target/live-cricket-*.jar /app.jar
USER 10001
ENTRYPOINT ["java","-jar","/app.jar"]
