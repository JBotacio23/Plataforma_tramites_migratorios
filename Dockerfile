# syntax=docker/dockerfile:1
# Imagen multi-etapa: frontend (Node 24) -> backend (JDK 22 compila a release 21) -> runtime (JRE 21).

FROM node:24-alpine AS frontend
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json frontend/
RUN cd frontend && npm ci --no-audit --no-fund
COPY frontend frontend
# vite.config.js escribe en ../src/main/resources/static
RUN cd frontend && npm run build

FROM maven:3.9-eclipse-temurin-22 AS backend
WORKDIR /build
COPY pom.xml .
RUN mvn -q -B dependency:go-offline -DskipFrontend
COPY src src
COPY --from=frontend /build/src/main/resources/static src/main/resources/static
RUN mvn -q -B package -DskipTests -DskipFrontend

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S app && adduser -S app -G app && apk add --no-cache fontconfig ttf-dejavu
WORKDIR /app
COPY --from=backend /build/target/portal-tramites.jar app.jar
# Arranque mas rapido (CDS, Java 21): se extrae el jar y una corrida de entrenamiento con la MISMA JVM guarda las
# clases cargadas hasta refrescar el contexto. Sin base de datos en el build: Flyway apagado y Hikari sin conectar.
# Si el entrenamiento falla, el build sigue y la app arranca igual (-Xshare:auto ignora un archivo ausente).
RUN java -Djarmode=tools -jar app.jar extract --destination application && rm app.jar \
    && (java -XX:ArchiveClassesAtExit=application/app.jsa -Dspring.context.exit=onRefresh \
         -jar application/app.jar --spring.flyway.enabled=false \
         --spring.datasource.hikari.initialization-fail-timeout=-1 > /tmp/cds.log 2>&1 \
         || (echo "CDS: entrenamiento terminado (context.exit sale con codigo distinto de 0)")) \
    && ls -la application/ && rm -f /tmp/cds.log
COPY docker/supabase-prod-ca-2021.crt /app/supabase-prod-ca-2021.crt
USER app
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-XX:SharedArchiveFile=/app/application/app.jsa", "-Xshare:auto", "-jar", "/app/application/app.jar"]
