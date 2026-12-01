# Stage 1 - Build
FROM eclipse-temurin:25-jdk AS build

WORKDIR /app

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN chmod +x mvnw

RUN ./mvnw -B dependency:go-offline

COPY src/ src/

RUN ./mvnw -B clean package -DskipTests

# Stage 2 - Runtime
FROM eclipse-temurin:25-jre

WORKDIR /app

RUN groupadd --system filepulse \
    && useradd --system --gid filepulse filepulse

COPY --from=build --chown=filepulse:filepulse /app/target/*.jar app.jar

RUN mkdir -p files/entrada \
    files/processamento \
    files/processados \
    files/erro \
    files/rejeitados \
    && chown -R filepulse:filepulse /app

USER filepulse

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]