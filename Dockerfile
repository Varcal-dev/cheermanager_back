# ---- Etapa 1: compilar ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY src src
# maven.test.skip=true NO compila ni ejecuta las pruebas (-DskipTests las omite pero SI las compila): un error en un test no
# impide construir la imagen, y el build es mas rapido. Las pruebas ya las corre el job "mvn verify" del CI.
RUN ./mvnw -q -B -Dmaven.test.skip=true -Djacoco.skip=true package && cp target/*.jar app.jar

# ---- Etapa 2: ejecutar ----
FROM eclipse-temurin:21-jre
RUN useradd --system --create-home --uid 10001 cheer
# Fotos y documentos: carpeta propia de "cheer" y fuera de /app (que es de root). El compose monta aqui el volumen
# `uploads`; un volumen nuevo hereda este dueno, asi que la API puede escribir y los archivos sobreviven a recrear el contenedor.
RUN mkdir -p /data/uploads && chown cheer:cheer /data/uploads
ENV UPLOAD_DIR=/data/uploads
WORKDIR /app
COPY --from=build /app/app.jar app.jar
USER cheer
EXPOSE 8081
# Zona horaria de la JVM: LocalDateTime.now() (auditoria, consentimientos, pagos...) debe ser hora de Bogota (OPS-01).
# -Duser.timezone usa la base de zonas del propio JDK: no depende de tzdata en la imagen.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -Duser.timezone=America/Bogota"
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD wget -qO- http://localhost:8081/actuator/health || exit 1
ENTRYPOINT ["sh","-c","exec java $JAVA_OPTS -jar app.jar"]
