# Fase 14 — Teoría: contenerización con Docker

Este documento recoge los conceptos que aparecen por primera vez en la Fase 14 (`Dockerfile` y `docker compose` con API + Postgres), comparando el código de la Fase 14 (commit `dacee92`) contra el de la Fase 13 (`121d0fb`).

No se repiten aquí:
- el uso de contenedores **desde los tests** con Testcontainers (Fase 10);
- *fail fast* y variables de entorno (Fase 9);
- la CI (Fase 11);
- el experimento de control.

`docker-compose.yml` existía desde la Fase 0, pero solo con Postgres y sin documentar: aquí se explica lo que se le añade.

Igual que en la Fase 11, el documento tiene **dos partes**: el proceso seguido, con sus porqués, y después los conceptos.

---

# Parte A — El proceso, paso a paso

| # | Paso | Por qué |
|---|---|---|
| 1 | Consultar en Docker Hub las etiquetas de `eclipse-temurin` para Java 25 y sus **tamaños** (sin descargar nada) | Elegir la imagen base con datos: JDK 135 MB, JRE Ubuntu 101 MB, JRE Alpine 71 MB (comprimidas) |
| 2 | Elegir `25-jdk-noble` para compilar y `25-jre-noble` para ejecutar | JRE: lo mínimo para ejecutar. Ubuntu frente a Alpine: compatibilidad (glibc) frente a 30 MB. Versión del sistema fijada (`noble`) |
| 3 | Escribir el `Dockerfile` en dos etapas y el `.dockerignore` | Imagen final sin código fuente ni Maven; ningún secreto local dentro |
| 4 | Primera construcción: 66 s, contexto de **224 KB**, imagen de **561 MB** | Comprobar que `.dockerignore` funciona (no viajaron `target/` ni `.git`) |
| 5 | Medir capa a capa (`docker history`) y la etapa de compilación por separado: **1,02 GB** | Cuantificar el ahorro de las dos etapas (casi la mitad) y qué parte es nuestra (jar de 64 MB) |
| 6 | Añadir el servicio `api` a `docker-compose.yml`, con *healthcheck* de Postgres y `JWT_SECRET` obligatorio (`:?`) | Arranque ordenado, conexión por nombre de servicio y *fail fast* |
| 7 | **Hallazgo:** con `:?`, `docker compose up -d db` (tu flujo para desarrollar desde el IDE) también fallaba sin `JWT_SECRET` | Compose interpreta las variables de **todo** el archivo, no solo las del servicio que pides |
| 8 | Probar *profiles* de Compose como solución: **no** lo evitan | Comprobado con una copia del archivo, no supuesto |
| 9 | **Te pregunté** y elegiste: `JWT_SECRET` opcional en Compose y la app avisa con un mensaje claro | Mantener tu flujo de trabajo sin perder el *fail fast* |
| 10 | `JwtService` valida el secreto (mínimo 32 bytes), con test; quitar el reinicio automático de la API | Mensaje que dice qué hacer, y sin bucle de reinicios |
| 11 | Escenario de control: API sin `JWT_SECRET` → `Exited (1)`, **0 reinicios**, mensaje nuevo en el log; Postgres sigue sano | Verificar el comportamiento elegido |
| 12 | Escenario normal (secretos como variables del proceso, nunca en archivos): health, Swagger UI, registro, **búsqueda real en TMDb**, grupo, post, puntuación y ranking **dentro del contenedor** | La pila completa funciona de extremo a extremo |
| 13 | Dentro del contenedor: usuario `spring` (uid 999), PID 1 = `java`, `app.jar` de solo lectura | Verificar las decisiones de seguridad del `Dockerfile` |
| 14 | Parar la API: **0,9 s**, `Graceful shutdown complete`, código 143 | Verificar que la señal de parada llega a Java |
| 15 | Cambiar solo código y reconstruir: **12 s** (frente a 66 s); la descarga de dependencias sale de la caché | Verificar el orden de las instrucciones |
| 16 | Comprobar que un `Dockerfile` con fin de línea CRLF (Windows) también construye: sí | El aviso de Git sobre CRLF no era un problema; no se cambia nada innecesario |
| 17 | `mvnw -B verify`: 91/91; commit | Ciclo habitual |

---

# Parte B — Los conceptos

## 1. Imagen, contenedor y `Dockerfile`

**Qué es.**
- **Imagen:** un paquete **inmutable** con todo lo necesario para ejecutar un programa (sistema base, Java, el jar). Es como una plantilla.
- **Contenedor:** una **ejecución** de una imagen, un proceso aislado con su propio sistema de archivos, red y procesos. De una imagen pueden salir muchos contenedores.
- **`Dockerfile`:** la **receta** para construir una imagen. Cada instrucción (`FROM`, `COPY`, `RUN`...) produce una **capa**, y la imagen es la pila de esas capas.

**Para qué sirve.** "En mi máquina funciona" deja de ser un problema. La imagen lleva **exactamente** la versión de Java y la configuración con la que se probó, y se ejecuta igual en tu portátil, en la CI o en el servidor de despliegue.

**Por qué se ha usado en este proyecto.** Para dos criterios de "acabado":
- **Arranque con un solo comando:** `docker compose up` levanta la API y la base de datos en cualquier máquina con Docker.
- **Base del despliegue de la Fase 15:** la mayoría de plataformas ejecutan directamente una imagen Docker.

**Cómo funciona conceptualmente.** `docker history` muestra las capas de nuestra imagen. Las de abajo vienen de la imagen base (Ubuntu, paquetes, el JRE de 201 MB) y las de arriba son nuestras (el usuario `spring` y el jar de 64 MB). Las capas se **comparten**: si dos imágenes usan la misma base, esa base se guarda una sola vez.

**Ejemplo aislado:**

```dockerfile
FROM eclipse-temurin:25-jre-noble
COPY app.jar /app/app.jar
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
```

**Ejemplo en el proyecto:** [`Dockerfile`](Dockerfile), y su resultado `sharebox-api:local` (561 MB sin comprimir).

---

## 2. Elegir la imagen base: JDK o JRE, distribución y etiqueta fija

**Qué es.** La imagen base (`FROM`) es el punto de partida. Para Java hay que decidir tres cosas:
- **JDK o JRE:** el JDK trae el compilador y las herramientas de desarrollo; el JRE, solo lo necesario para **ejecutar**.
- **La distribución del sistema:** Ubuntu (`noble`, `jammy`...) o Alpine, mucho más pequeña.
- **Una etiqueta que se mueve o una fija:** `25-jre` cambia de sistema base cuando el publicador decide; `25-jre-noble` fija Ubuntu 24.04 LTS.

**Para qué sirve elegir bien.** Cada megabyte de la imagen se sube, se descarga y se almacena en cada despliegue, y cada paquete instalado es superficie de ataque.

**Por qué se ha usado en este proyecto.** Se consultaron en la API de Docker Hub, **sin descargar nada**, las etiquetas que existen para Java 25 y sus tamaños comprimidos:

| Imagen | Tamaño (amd64) |
|---|---|
| `25-jdk-noble` | 135 MB |
| `25-jre-noble` | 101 MB |
| `25-jre-alpine` | 71 MB |

- **Para compilar**, el JDK: hace falta el compilador.
- **Para ejecutar**, el JRE.
- **Ubuntu frente a Alpine.** Alpine usa una biblioteca básica del sistema distinta (**musl** en lugar de **glibc**). Java la soporta, pero es una fuente conocida de diferencias sutiles, y ahorrar 30 MB no compensaba ese riesgo.
- **Etiqueta fija `noble`**, para que la imagen no cambie de sistema base por sorpresa en una reconstrucción futura.

**Cómo funciona conceptualmente.** La etiqueta es un nombre que apunta a una versión concreta de la imagen (un *digest* `sha256:...`, visible en el log de la construcción). Fijar la etiqueta reduce los cambios inesperados, aunque los parches de seguridad dentro de `25-jre-noble` sí llegan al reconstruir, que es lo deseable.

**Ejemplo aislado:**

```dockerfile
FROM eclipse-temurin:25-jre            # puede pasar de Ubuntu 24.04 a 26.04 sin avisar
FROM eclipse-temurin:25-jre-noble      # siempre Ubuntu 24.04 LTS
```

**Ejemplo en el proyecto:** `FROM eclipse-temurin:25-jdk-noble AS build` y `FROM eclipse-temurin:25-jre-noble`.

---

## 3. El contexto de construcción y `.dockerignore`

**Qué es.** Al ejecutar `docker build .`, Docker empaqueta la carpeta `.` (el **contexto**) y se la envía al motor de Docker. Solo lo que está en el contexto puede copiarse con `COPY`. `.dockerignore` dice qué **no** enviar, con la misma sintaxis que `.gitignore`.

**Para qué sirve.**
- **Rapidez:** no enviar cientos de megas de `target/` o `.git/`.
- **Seguridad:** que un `COPY . .` descuidado no meta en la imagen un `.env` con secretos. Cualquiera que tenga la imagen podría extraerlo.

**Por qué se ha usado en este proyecto.** El `.dockerignore` excluye:
- `.env`, el más importante por los secretos;
- `target/`;
- `.git/` y `.github/`;
- configuraciones de IDE;
- documentación;
- `.context/` y `.claude/`.

Resultado medido: el contexto enviado fue de **224 KB**. Además, el `Dockerfile` copia solo rutas concretas (`mvnw`, `pom.xml`, `.mvn`, `src`), nunca la carpeta entera. Son dos barreras independientes.

**Cómo funciona conceptualmente.** `.dockerignore` actúa **antes** de que nada llegue a Docker, así que lo excluido no puede filtrarse ni por error en una instrucción futura.

**Ejemplo aislado:**

```
# .dockerignore
.env
node_modules/
.git/
```

**Ejemplo en el proyecto:** [`.dockerignore`](.dockerignore).

---

## 4. Construcción en varias etapas (*multi-stage build*)

**Qué es.** Un `Dockerfile` puede tener varios `FROM`. Cada uno empieza una **etapa** nueva, y una etapa puede copiar archivos de otra anterior (`COPY --from=build ...`). Solo la **última** etapa es la imagen final; todo lo demás se descarta.

**Para qué sirve.** Para compilar con todas las herramientas necesarias sin que ninguna llegue a la imagen que se ejecuta en producción.

**Por qué se ha usado en este proyecto.**
- **Etapa 1 (`build`):** JDK, Maven Wrapper, todo el código fuente y todas las dependencias de compilación.
- **Etapa 2:** solo el JRE y el jar final.

Medido:

| | Tamaño |
|---|---|
| Etapa de compilación | **1,02 GB** |
| Imagen final | **561 MB** |

Además del tamaño, la imagen final no contiene el código fuente ni el compilador: hay menos que atacar.

**Cómo funciona conceptualmente.** `AS build` da nombre a la etapa. `--target build` permite construir solo esa etapa, que es como se midió su tamaño.

**Ejemplo aislado:**

```dockerfile
FROM node:22 AS build
COPY . .
RUN npm ci && npm run build

FROM nginx:alpine
COPY --from=build /dist /usr/share/nginx/html   # solo los archivos estáticos generados
```

**Ejemplo en el proyecto** ([`Dockerfile`](Dockerfile)):

```dockerfile
FROM eclipse-temurin:25-jdk-noble AS build
...
RUN ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:25-jre-noble
...
COPY --from=build /workspace/target/sharebox-api-*.jar app.jar
```

---

## 5. La caché de capas y el orden de las instrucciones

**Qué es.** Docker guarda cada capa en caché. Al reconstruir, reutiliza una capa si su instrucción y sus archivos de entrada no han cambiado. Pero en cuanto **una** capa cambia, **todas las siguientes** se reconstruyen.

**Para qué sirve.** Ordenando las instrucciones de lo que menos cambia a lo que más, las reconstrucciones habituales (cambios de código) son mucho más rápidas.

**Por qué se ha usado en este proyecto.** Descargar las dependencias de Maven es lo más lento, y solo cambia cuando cambia `pom.xml`. Por eso el `Dockerfile` hace tres cosas en este orden:
1. Copia **solo** `mvnw`, `pom.xml` y `.mvn`.
2. Ejecuta `dependency:go-offline`, que descarga las dependencias.
3. Copia `src` y compila.

Medido, tras cambiar una línea de código:

| Construcción | Tiempo |
|---|---|
| Primera (sin caché) | 66 s |
| Tras cambiar solo código | **12 s** |

El log lo confirma: los pasos hasta `dependency:go-offline` salen como `CACHED`, y solo se repiten la copia de `src` y la compilación.

**Cómo funciona conceptualmente.** Si se hubiera hecho `COPY . .` al principio, cualquier cambio en cualquier archivo invalidaría la capa de dependencias, y cada construcción volvería a descargarlas todas.

**Ejemplo aislado:**

```dockerfile
COPY package.json package-lock.json ./
RUN npm ci                 # se reutiliza mientras no cambien las dependencias
COPY . .                   # el código, que cambia constantemente, va después
```

**Ejemplo en el proyecto:**

```dockerfile
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q package -DskipTests
```

---

## 6. Por qué la imagen no ejecuta los tests

**Qué es.** Una decisión de reparto de responsabilidades: **la CI verifica, la imagen empaqueta.**

**Para qué sirve.** Evita duplicar trabajo y un problema técnico concreto.

**Por qué se ha hecho así en este proyecto.** Los tests de integración usan Testcontainers, que necesita un Docker disponible. Dentro de un `docker build` no lo hay, salvo con configuraciones complicadas y poco seguras, como montar el socket de Docker dentro de la construcción. Los 91 tests ya se ejecutan en la CI en cada push (Fase 11), así que la imagen compila con `-DskipTests`. El comentario del `Dockerfile` lo deja explicado para quien lo lea.

**Cómo funciona conceptualmente.** El orden correcto en un despliegue es: CI en verde → construir la imagen → desplegarla. En la Fase 15 la plataforma construirá la imagen a partir de un commit que la CI ya ha validado.

**Ejemplo aislado:** un pipeline típico tiene los pasos `test` → `build image` → `deploy`, y cada uno solo se ejecuta si el anterior pasa.

**Ejemplo en el proyecto:** `RUN ./mvnw -B -q package -DskipTests`.

---

## 7. Un contenedor sin privilegios: usuario no root

**Qué es.** Por defecto, el proceso de un contenedor se ejecuta como **root**. Crear un usuario propio y cambiar a él con `USER` hace que el proceso no tenga privilegios de administrador dentro del contenedor.

**Para qué sirve.** Es **defensa en profundidad**. Si un fallo de la aplicación permitiera a un atacante ejecutar código, tendría muchos menos permisos: no podría instalar paquetes ni modificar el sistema, y le costaría más escapar del contenedor.

**Por qué se ha usado en este proyecto.** Se crea el usuario de sistema `spring` y se cambia a él justo después de copiar el jar. Verificado dentro del contenedor en ejecución:

```
usuario: uid=999(spring) gid=999(spring) groups=999(spring)
-rw-r--r-- 1 root root 64185010 Oct  9 18:59 app.jar
```

Hay un detalle a favor: el jar pertenece a `root` y es de **solo lectura** para `spring`. Aunque alguien controlara el proceso, no podría reescribir la aplicación.

**Cómo funciona conceptualmente.** Todo lo que va **antes** de `USER` (crear el usuario, copiar archivos) se ejecuta como root, y todo lo que va **después**, incluido el `ENTRYPOINT`, como el nuevo usuario.

**Ejemplo aislado:**

```dockerfile
RUN useradd --system appuser
USER appuser
```

**Ejemplo en el proyecto:**

```dockerfile
RUN groupadd --system spring && useradd --system --gid spring --no-create-home spring
COPY --from=build /workspace/target/sharebox-api-*.jar app.jar
USER spring
```

---

## 8. `ENTRYPOINT` en forma *exec*, el proceso 1 y la parada ordenada

**Qué es.** `ENTRYPOINT` puede escribirse de dos formas:
- **Forma *shell*** (`ENTRYPOINT java -jar app.jar`): Docker arranca un `sh` y este arranca Java. El proceso principal del contenedor (**PID 1**) es `sh`.
- **Forma *exec*** (`ENTRYPOINT ["java", "-jar", "app.jar"]`): Java **es** el PID 1.

Al parar un contenedor, Docker envía la señal **SIGTERM** al PID 1. Si el proceso no termina en 10 segundos, le envía **SIGKILL**, que lo mata sin más.

**Para qué sirve.** Con la forma *shell*, la señal le llega a `sh`, que normalmente **no** se la pasa a Java. Java no se entera, y a los 10 segundos lo matan a la fuerza: peticiones a medias, conexiones sin cerrar.

**Por qué se ha usado en este proyecto.** Con la forma *exec*, Spring recibe SIGTERM y hace una **parada ordenada**: deja de aceptar peticiones, termina las que están en curso y cierra JPA y el pool de conexiones. Medido al parar la API:
- tardó **0,9 s**, no 10;
- el log muestra `Graceful shutdown complete`, `Closing JPA EntityManagerFactory` y `HikariPool-1 - Shutdown completed`;
- el código de salida fue **143** (= 128 + 15, siendo 15 el número de SIGTERM), que significa "terminó por la señal de parada", lo normal.

Dentro del contenedor, `/proc/1/cmdline` confirma que el PID 1 es `java -XX:MaxRAMPercentage=75 -jar app.jar`.

**Cómo funciona conceptualmente.** En la Fase 15 importará todavía más: las plataformas paran y arrancan contenedores en cada despliegue, y una parada brusca cortaría las peticiones de los usuarios.

**Ejemplo aislado:**

```dockerfile
ENTRYPOINT java -jar app.jar          # shell: PID 1 = sh, Java no recibe SIGTERM
ENTRYPOINT ["java", "-jar", "app.jar"] # exec: PID 1 = java
```

**Ejemplo en el proyecto:** `ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]`.

---

## 9. La JVM dentro de un contenedor: `MaxRAMPercentage`

**Qué es.** La JVM moderna detecta que está en un contenedor y lee su **límite de memoria**. Por defecto, reserva como máximo un **25 %** de esa memoria para el *heap* (donde viven los objetos). `-XX:MaxRAMPercentage` cambia ese porcentaje.

**Para qué sirve.** El 25 % está pensado para máquinas compartidas por muchos programas. En un contenedor que **solo** ejecuta nuestra app, usar un 25 % desperdicia memoria pagada. Con 512 MB, por ejemplo, solo 128 MB serían para el *heap*.

**Por qué se ha usado en este proyecto.** Las plataformas gratuitas o baratas de la Fase 15 suelen dar muy poca memoria. Con un 75 %, el *heap* puede crecer bastante más. El 25 % restante queda para lo que la JVM necesita fuera del *heap* (código compilado, hilos, metaspace) y para el sistema.

**Cómo funciona conceptualmente.** No conviene poner un 100 %. Si el total que usa el proceso supera el límite del contenedor, el sistema lo **mata** sin avisar (*OOM killer*), y eso es peor que un error de memoria de Java, que al menos queda en el log.

**Ejemplo aislado:**

```bash
docker run -m 512m imagen   # contenedor con 512 MB; la JVM se adapta a ese límite
```

**Ejemplo en el proyecto:** el parámetro `-XX:MaxRAMPercentage=75` del `ENTRYPOINT`.

---

## 10. Varios servicios en Compose: la red interna y los nombres de servicio

**Qué es.** Docker Compose crea una **red privada** para los servicios de un mismo `docker-compose.yml`. Dentro de esa red, cada servicio es accesible por su **nombre**: un DNS interno resuelve `db` a la IP del contenedor de Postgres.

**Para qué sirve.** Para que los servicios se encuentren sin IPs fijas. Y para entender un error clásico: **dentro de un contenedor, `localhost` es el propio contenedor**, no tu máquina ni otro contenedor.

**Por qué se ha usado en este proyecto.** Fuera de Docker (IDE o `./mvnw`), la app se conecta a `localhost:5432`, porque Compose publica el puerto de Postgres en tu máquina. Dentro de Compose, la API usa `jdbc:postgresql://db:5432/redsocial`. Por eso `docker-compose.yml` fija su propia `DB_URL` y no usa la de `.env`. El comentario de `.env.example` lo aclara.

**Cómo funciona conceptualmente.** `ports: "8080:8080"` publica el puerto del contenedor en tu máquina (`host:contenedor`). Sin esa línea, el servicio seguiría siendo accesible **desde otros contenedores** de la red, pero no desde tu navegador.

**Ejemplo aislado:**

```yaml
services:
  web:
    environment:
      REDIS_URL: redis://cache:6379   # "cache" = nombre del otro servicio
  cache:
    image: redis:7
```

**Ejemplo en el proyecto** ([`docker-compose.yml`](docker-compose.yml)):

```yaml
# Dentro de la red de Compose, Postgres se llama "db" (el nombre del servicio), no localhost.
DB_URL: jdbc:postgresql://db:5432/redsocial
```

---

## 11. Arranque ordenado: `healthcheck` y `depends_on: condition: service_healthy`

**Qué es.**
- **`healthcheck`:** un comando que Docker ejecuta periódicamente dentro del contenedor para saber si el servicio está **listo**, no solo si su proceso existe. El estado pasa de `starting` a `healthy` (o a `unhealthy`).
- **`depends_on` con `condition: service_healthy`:** un servicio no arranca hasta que el otro está `healthy`.

**Para qué sirve.** Postgres tarda unos segundos en aceptar conexiones después de que su contenedor arranca. Un `depends_on` simple solo espera a que el contenedor **exista**: la API arrancaría, Flyway intentaría conectar y fallaría.

**Por qué se ha usado en este proyecto.** El *healthcheck* usa `pg_isready`, la herramienta de Postgres que responde "acepta conexiones" o "no". Verificado: con solo la base de datos levantada, su estado llegó a `healthy`, y la API, al arrancar, ya la encontró disponible.

**Cómo funciona conceptualmente.**
- **`interval: 5s`:** comprobar cada 5 segundos.
- **`timeout: 3s`:** dar la comprobación por fallida si tarda más.
- **`retries: 10`:** fallos seguidos antes de declarar el servicio `unhealthy`.

**Ejemplo aislado:**

```yaml
healthcheck:
  test: ["CMD", "redis-cli", "ping"]
  interval: 5s
```

**Ejemplo en el proyecto:**

```yaml
healthcheck:
  test: ["CMD-SHELL", "pg_isready -U redsocial_user -d redsocial"]
  interval: 5s
  timeout: 3s
  retries: 10
...
depends_on:
  db:
    condition: service_healthy
```

---

## 12. Variables en Compose: `.env`, `${VAR:-valor}`, `${VAR:?mensaje}`, y la decisión sobre `JWT_SECRET`

**Qué es.** Compose sustituye las expresiones `${...}` del archivo con variables del **entorno** o, si no están, del archivo **`.env`** de la misma carpeta, que lee automáticamente. Hay tres formas:

| Sintaxis | Si la variable falta o está vacía |
|---|---|
| `${VAR}` | Se sustituye por vacío |
| `${VAR:-valor}` | Usa `valor` |
| `${VAR:?mensaje}` | **Compose se niega a continuar** y muestra `mensaje` |

**Para qué sirve.** Para no escribir secretos en `docker-compose.yml` y para decidir qué es obligatorio.

**Por qué es relevante en este proyecto: el hallazgo y la decisión.** La primera versión exigía `JWT_SECRET` con `:?`, como *fail fast* a nivel de Compose. Sin la variable, la validación (`docker compose config`) fallaba con un mensaje claro: bien. Pero al probar `docker compose up -d db`, tu forma de levantar solo Postgres para trabajar desde el IDE, **también falló**, aunque Postgres no usa `JWT_SECRET`. El motivo es que Compose interpreta las variables de **todo** el archivo, no solo de los servicios que vas a arrancar.

Probé una alternativa, los *profiles* de Compose (servicios que solo arrancan si se piden), y comprobé con una copia del archivo que **tampoco** lo evitan. Con las dos opciones claras, elegiste:
- **En Compose, `JWT_SECRET` es opcional** (`${JWT_SECRET:-}`), y `docker compose up -d db` funciona siempre.
- **La responsabilidad pasa a la app:** `JwtService` comprueba que el secreto tenga al menos 32 bytes y, si no, se niega a arrancar con un mensaje que explica qué hacer. Lleva su test.
- **La API, sin `restart` automático.** Con un error de configuración, un `restart: unless-stopped` la reiniciaría en bucle para siempre, repitiendo el mismo error. Mejor que se pare una vez con el mensaje claro.

Verificado con un escenario de control (la API sin `JWT_SECRET`):

```
api  exited   Exited (1)
db   running  Up (healthy)
JWT_SECRET no está definido o es demasiado corto (0 bytes; mínimo 32). Defínelo en el entorno o en .env, p. ej. con: openssl rand -base64 48
reinicios: 0
```

**Cómo funciona conceptualmente.** Las variables del entorno tienen prioridad sobre las de `.env`. Por eso la verificación pudo pasar `JWT_SECRET` y la API key de TMDb **como variables del proceso**, sin escribirlas en ningún archivo, siguiendo la regla del proyecto sobre secretos.

**Ejemplo aislado:**

```yaml
environment:
  LOG_LEVEL: ${LOG_LEVEL:-info}                 # opcional, con valor por defecto
  API_TOKEN: ${API_TOKEN:?Falta API_TOKEN}       # obligatorio: Compose no continúa sin él
```

**Ejemplo en el proyecto** ([`docker-compose.yml`](docker-compose.yml) y [`JwtService.java`](src/main/java/com/sharebox/sharebox_api/modules/auth/JwtService.java)):

```yaml
# Opcional AQUÍ a propósito: Compose interpreta todo el archivo, y exigirla impediría levantar
# solo la base de datos ("docker compose up -d db"). Si falta, es la app la que no arranca...
JWT_SECRET: ${JWT_SECRET:-}
```

```java
if (secretBytes.length < MIN_SECRET_BYTES) {
    throw new IllegalStateException("JWT_SECRET no está definido o es demasiado corto (" + secretBytes.length
            + " bytes; mínimo " + MIN_SECRET_BYTES + "). Defínelo en el entorno o en .env, "
            + "p. ej. con: openssl rand -base64 48");
}
```

---

## Resumen de conceptos nuevos

1. Imagen, contenedor y `Dockerfile`; las capas de una imagen y cómo inspeccionarlas con `docker history`.
2. Elegir la imagen base: JDK para compilar y JRE para ejecutar, Ubuntu frente a Alpine (glibc/musl), y una etiqueta fija (`noble`) en vez de una que se mueve.
3. El contexto de construcción y `.dockerignore`: velocidad (224 KB) y que ningún `.env` acabe en una imagen.
4. Construcción en varias etapas: de 1,02 GB a 561 MB, sin código fuente ni compilador en producción.
5. La caché de capas y el orden de las instrucciones: de 66 s a 12 s al cambiar solo código.
6. Por qué la imagen no ejecuta los tests: la CI verifica, la imagen empaqueta.
7. Usuario no root (`USER`) como defensa en profundidad, y el jar de solo lectura.
8. `ENTRYPOINT` en forma *exec*: Java como PID 1, SIGTERM, parada ordenada en 0,9 s y el código de salida 143.
9. La JVM en un contenedor y `-XX:MaxRAMPercentage=75`.
10. La red interna de Compose: los servicios se encuentran por nombre (`db`), y `localhost` dentro de un contenedor es el propio contenedor.
11. Arranque ordenado con `healthcheck` (`pg_isready`) y `depends_on: condition: service_healthy`.
12. Variables en Compose (`.env`, `:-`, `:?`), el hallazgo de que Compose interpreta todo el archivo (también con *profiles*), y la decisión de validar `JWT_SECRET` en la app y no reiniciar en bucle.
