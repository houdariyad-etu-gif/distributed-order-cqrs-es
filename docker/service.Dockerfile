# syntax=docker/dockerfile:1
# Generic Spring Boot service image. The build context must be the project root,
# so a single multi-module Maven reactor can satisfy inter-module dependencies.
#
#   docker build -f docker/service.Dockerfile --build-arg MODULE=customer-command-service -t dos/customer-command .
ARG MODULE
ARG JAVA_VERSION=21

FROM maven:3.9-eclipse-temurin-${JAVA_VERSION} AS build
WORKDIR /build
COPY pom.xml ./
COPY common/pom.xml common/
COPY ${MODULE}/pom.xml ${MODULE}/
RUN mvn -B -q -pl ${MODULE} -am dependency:go-offline || true
COPY . .
RUN mvn -B -q -pl ${MODULE} -am -DskipTests package

FROM eclipse-temurin:${JAVA_VERSION}-jre-jammy
WORKDIR /app
ARG MODULE
ARG JAVA_OPTS=-Xmx384m
COPY --from=build /build/${MODULE}/target/*.jar app.jar
ENV JAVA_OPTS=${JAVA_OPTS}
ENTRYPOINT ["sh","-c","java $JAVA_OPTS -jar /app/app.jar"]
