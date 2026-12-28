FROM maven:3.9-eclipse-temurin-17

COPY pom.xml wait-for-it.sh /
RUN chmod +x wait-for-it.sh

COPY src /src
