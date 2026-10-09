# Imagen de Sharebox API en dos etapas: se compila con el JDK completo y solo el jar pasa a la imagen final,
# que lleva únicamente el JRE. Fuentes, Maven y sus dependencias de compilación no llegan a producción.

# ---------- Etapa 1: compilar ----------
FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /workspace

# Primero solo lo necesario para descargar dependencias: mientras pom.xml no cambie, Docker reutiliza
# esta capa en caché y no vuelve a descargarlas aunque cambie el código.
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -B -q dependency:go-offline

# Después el código. Los tests NO se ejecutan aquí: los de integración necesitan Docker (Testcontainers)
# y ya los ejecuta la CI en cada push (Fase 11) antes de que esta imagen se construya para desplegar.
COPY src src
RUN ./mvnw -B -q package -DskipTests

# ---------- Etapa 2: ejecutar ----------
FROM eclipse-temurin:25-jre-noble
WORKDIR /app

# Usuario sin privilegios: si alguien llegara a ejecutar código dentro del contenedor, no sería root.
RUN groupadd --system spring && useradd --system --gid spring --no-create-home spring

COPY --from=build /workspace/target/sharebox-api-*.jar app.jar
USER spring

EXPOSE 8080

# Forma "exec" (array JSON): java es el proceso principal (PID 1) y recibe directamente la señal de parada
# del contenedor, así Spring cierra ordenadamente. MaxRAMPercentage: por defecto la JVM solo usa el 25 %
# de la memoria del contenedor para el heap; en un contenedor dedicado a la app conviene más.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
