ARG PG_MAJOR=17
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
RUN mvn -B -ntp verify

FROM eclipse-temurin:21-jre-jammy AS java
FROM postgres:${PG_MAJOR}-bookworm
COPY --from=java /opt/java/openjdk /opt/java/openjdk
ENV PATH=/opt/java/openjdk/bin:$PATH SERVER_ADDRESS=0.0.0.0 COOKIE_SECURE=true
WORKDIR /app
RUN mkdir -p backups && chown -R 10001:10001 /app
COPY --from=build /build/target/qor-mobile-2.0.0.jar app.jar
USER 10001
ENTRYPOINT ["java","-jar","/app/app.jar"]
