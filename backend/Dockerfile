# Stage 1: Build with JDK 21 + Maven
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests package

# Stage 2: Minimal JRE 21 runtime (tuned for 2C2G servers via JAVA_OPTS)
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
ENV TZ=Asia/Shanghai
ENV JAVA_OPTS="-Xms192m -Xmx384m -XX:+UseSerialGC -Djava.security.egd=file:/dev/./urandom"
COPY --from=builder /build/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
