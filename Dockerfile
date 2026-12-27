# Etapa 1: Compilar y empaquetar el backend con Maven
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app

COPY pom.xml .
RUN mvn -q -B dependency:go-offline

COPY src ./src
RUN mvn -q -B clean package -Dmaven.test.skip=true

# Etapa 2: Imagen ligera para ejecutar el backend
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Usuario no-root para mayor seguridad
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

# Si tu pom.xml genera un JAR con dependencias (shade/assembly), ajusta el patrón si hace falta
COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080
ENV PORT=8080

USER appuser
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]