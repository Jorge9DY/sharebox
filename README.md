# Sharebox

[![CI](../../actions/workflows/ci.yml/badge.svg)](../../actions/workflows/ci.yml)

Red social para grupos de amigos: cada uno publica las películas que ve, el resto las puntúa de 1 a 5 estrellas y cada grupo tiene su propio ranking.

El proyecto es sobre todo un backend: una **API REST con Java 25, Spring Boot 4 y PostgreSQL**, con autenticación JWT, permisos por grupo, tests contra una base de datos real, integración continua y despliegue. Incluye un cliente web sencillo para probarla sin instalar nada.

**[Probar la demo](https://sharebox-demo.onrender.com)** (botón "cuenta de demo") | **[Documentación de la API en Swagger](https://sharebox-api.onrender.com/swagger-ui.html)**

> La demo usa un alojamiento gratuito que se duerme cuando nadie la visita. La primera carga puede tardar unos dos minutos.

![Un grupo en Sharebox: el marcador indica el puesto, cuánto falta para adelantar al siguiente y los tres primeros; debajo, las películas publicadas](docs/img/grupo.png)

## Qué hace

- Registro e inicio de sesión, con límite de intentos fallidos por email y por IP.
- Grupos con administradores y miembros: invitar, cambiar roles y expulsar conservando el historial.
- Búsqueda de películas en TMDB y publicación en un grupo, una vez por persona y película.
- Puntuaciones que se pueden cambiar o quitar; la media y el ranking se actualizan en la misma transacción.

## Decisiones técnicas

**El ranking no se calcula al leerlo.** Cada voto actualiza de forma incremental la media de la publicación y el total de su autor, así que leer el ranking es un `ORDER BY` sobre una columna. El precio es mantener una invariante: los totales deben cuadrar también al cambiar un voto, quitarlo o borrar la publicación, y también con votos simultáneos. Código: [`RatingService`](src/main/java/com/sharebox/sharebox_api/modules/ratings/RatingService.java)

**Un grupo nunca se queda sin administrador, ni con peticiones simultáneas.** Si dos administradores se degradan mutuamente a la vez, una transacción normal deja pasar a ambos. La fila del grupo se bloquea antes de comprobar la regla, y un test repite esa carrera 40 veces contra PostgreSQL. Código: [`GroupMemberService`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMemberService.java), [test](src/test/java/com/sharebox/sharebox_api/integration/LastAdminConcurrencyIntegrationTest.java)

**Los permisos dependen del grupo, no del usuario.** La misma persona puede administrar un grupo y ser miembro de otro, así que el JWT solo dice quién eres y cada servicio comprueba tu rol en ese grupo. Código: [`GroupAuthorizationService`](src/main/java/com/sharebox/sharebox_api/shared/security/GroupAuthorizationService.java)

**El límite de login no revela aciertos.** Agotados los intentos, la API responde `429` aunque la contraseña sea correcta; si no, un atacante sabría cuándo ha acertado. Código: [`LoginAttemptLimiter`](src/main/java/com/sharebox/sharebox_api/modules/auth/LoginAttemptLimiter.java)

El resto de decisiones, el modelo de datos y las reglas de negocio están en la [especificación técnica](docs/PROJECT_SPEC.md).

## Arquitectura

```mermaid
flowchart LR
    web[Cliente web] -->|JSON y JWT| api[API Spring Boot]
    api --> db[(PostgreSQL)]
    api -->|catálogo| tmdb[TMDB]
```

Es un monolito organizado por funcionalidad: cada módulo (`auth`, `groups`, `posts`, `ratings`…) reúne su controller, su servicio y su repositorio.

| | |
|---|---|
| Backend | Java 25, Spring Boot 4 (Web MVC, Security, Data JPA, Validation), Maven |
| Datos | PostgreSQL 16, migraciones con Flyway |
| Tests | JUnit, Mockito, Testcontainers |
| Documentación | OpenAPI y Swagger UI, generados desde el código |
| Cliente web | HTML, CSS y JavaScript, sin framework ni compilación |
| Entrega | Docker, GitHub Actions, Render y Neon |

## Ejecutarlo en local

Necesitas Docker.

```bash
cp .env.example .env
# Rellena JWT_SECRET en .env (mínimo 32 caracteres), por ejemplo con: openssl rand -base64 48
docker compose up --build
```

- Web: <http://localhost:3000>
- Swagger UI: <http://localhost:8080/swagger-ui.html>

Se crea un grupo de ejemplo y la cuenta `demo@sharebox.app`, con contraseña `sharebox-demo`. Para que el grupo tenga películas y poder buscarlas hace falta una [clave gratuita de TMDB](https://www.themoviedb.org/settings/api) en `TMDB_API_KEY`; sin ella, lo demás funciona igual.

## Tests

Con Java 25 y Docker en marcha:

```bash
./mvnw verify                                  # API: unitarios e integración
node --test tests/frontend/score.test.mjs      # lógica del marcador
```

Los de integración arrancan la aplicación completa contra un PostgreSQL 16 desechable y recorren la API por HTTP. Ninguno llama a TMDB.

## Limitaciones conocidas

- El límite de intentos de login se guarda en memoria: con varias instancias de la API haría falta un almacén compartido, como Redis.
- Un JWT no se puede revocar antes de que caduque, a los 60 minutos.
- Al publicar una película que aún no está en la caché local, la consulta a TMDB se hace con la transacción abierta.

## Autor

**Jorge Quintanero Lahoz**, estudiante de Desarrollo de Aplicaciones Multiplataforma. Busco prácticas como desarrollador backend con Java y Spring. [Mi perfil de GitHub](https://github.com/Jorge9DY)

---

Los datos y carteles de películas son de [TMDB](https://www.themoviedb.org). This product uses the TMDB API but is not endorsed or certified by TMDB.
