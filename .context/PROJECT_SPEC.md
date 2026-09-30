## Regla para agentes de IA

Este documento es la fuente de verdad arquitectónica y funcional del proyecto.

Antes de implementar una funcionalidad:
1. consultar este documento;
2. inspeccionar el código existente;
3. detectar contradicciones;
4. no cambiar decisiones documentadas silenciosamente.

Si una decisión documentada parece incorrecta o mejorable:
- explicar el problema;
- explicar alternativas;
- explicar trade-offs;
- esperar confirmación antes de modificar la decisión.

# Documentación técnica — Red social de películas (grupos + ratings)

> Este documento reúne todas las decisiones de diseño tomadas hasta ahora para que cualquier persona o IA que retome el proyecto tenga el contexto completo, incluyendo el razonamiento detrás de cada decisión, no solo el resultado final.

---

## 1. Descripción del producto

Red social donde los usuarios:
1. Se registran e inician sesión.
2. Crean o se unen a **grupos** (pueden estar solos o con otros usuarios).
3. Dentro de un grupo, publican **películas que han visto**, eligiéndolas de un catálogo externo (TMDb), con una breve descripción propia.
4. El resto de miembros del grupo puntúa cada publicación con un sistema de **1 a 5 estrellas**.
5. Existe un **ranking interno por grupo** que ordena a los usuarios según el total de estrellas recibidas por sus publicaciones.

### Roles dentro de un grupo
- `ADMIN`: puede gestionar miembros (invitar, cambiar rol, expulsar).
- `MEMBER`: rol estándar, puede publicar y puntuar.
- El rol es **contextual al grupo**, no global: un usuario puede ser admin en un grupo y member en otro simultáneamente.

---

## 2. Principios de diseño acordados

- **Monolito modular**, no microservicios. Justificación: es un side project en solitario, sin usuarios aún, sin presupuesto para infraestructura distribuida. La escalabilidad prematura (microservicios, sharding, colas desde el día 1) se descartó explícitamente por ser esfuerzo no proporcional al riesgo real del proyecto en esta fase.
- **Escalabilidad preparada, no implementada de más**: se diseñan índices, desnormalización de contadores y separación de módulos con límites claros desde el inicio (bajo coste, alto retorno futuro), pero se evita construir infraestructura compleja (colas, sharding, multi-región) que no se necesita todavía.
- **Un dato, una fuente de verdad**: cualquier valor que se pueda derivar de una relación existente (ej. "qué nota dio un usuario a un post") no se duplica en otra tabla; se consulta mediante la relación (`Rating` vinculado por `UNIQUE(post_id, rater_user_id)`).
- **Contadores agregados desnormalizados cuando el coste de recalcular en caliente es alto y la frecuencia de lectura también** (ranking, media de estrellas por post). Se actualizan de forma incremental y transaccional en el momento de la escritura, no mediante `SUM`/`AVG` en cada lectura.
- **Reglas de negocio en la capa de servicio, nunca en el controller ni en la entidad JPA.** Las entidades son solo mapeo a tabla.
- **DTOs siempre en el contrato de API**, nunca se exponen entidades JPA directamente (evita fugas de campos internos y acoplamiento del contrato público al esquema de base de datos).
- **Roles de grupo autorizados con lógica de servicio explícita**, no con `@PreAuthorize`/roles globales de Spring Security, porque el rol es contextual a un `groupId`, no fijo en el token JWT.

---

## 3. Decisiones de producto clave (con su razonamiento)

| Decisión | Resolución | Por qué |
|---|---|---|
| ¿El ranking es de usuarios o de películas? | **De usuarios**, por estrellas totales recibidas | Es lo que da valor de gamificación social al producto |
| ¿El ranking es global o por grupo? | **Por grupo** | Un ranking global mezclaría grupos de tamaños muy distintos, sin sentido competitivo |
| ¿Un usuario puede subir la misma película dos veces en el mismo grupo? | **No** | Constraint `UNIQUE(group_id, user_id, movie_id)` |
| ¿Un usuario puede puntuar su propio post? | **No** | Evita manipulación trivial del propio ranking |
| ¿Se puede editar una puntuación ya dada? | **Sí** | Mejor UX; implica que el recálculo de medias/totales debe soportar update, no solo insert |
| ¿Qué pasa al expulsar/degradar a un miembro? | **Soft delete** (`status = REMOVED`), posts y ratings se conservan siempre | Evita pérdida de histórico y evita que un admin vacíe el ranking expulsando gente |
| ¿Puede el único admin de un grupo auto-degradarse o auto-expulsarse? | **No, si es el último admin activo** | Evita grupos huérfanos sin nadie que pueda gestionar roles |
| ¿De dónde sale el catálogo de películas? | **API externa de TMDb**, con caché local en tabla `Movie` (find-or-create por `tmdb_id`) | Reinventar una base de datos de películas propia sería un desperdicio de esfuerzo enorme |

---

## 4. Modelo de datos (esquema relacional, PostgreSQL)

```sql
users
  id BIGSERIAL PK
  email VARCHAR UNIQUE NOT NULL
  username VARCHAR UNIQUE NOT NULL
  password_hash VARCHAR NOT NULL
  created_at TIMESTAMP NOT NULL

groups
  id BIGSERIAL PK
  name VARCHAR NOT NULL
  owner_id BIGINT FK -> users(id)
  created_at TIMESTAMP NOT NULL

group_members
  id BIGSERIAL PK
  group_id BIGINT FK -> groups(id)
  user_id BIGINT FK -> users(id)
  role VARCHAR ('ADMIN' | 'MEMBER')
  status VARCHAR ('ACTIVE' | 'REMOVED') DEFAULT 'ACTIVE'
  total_score INT DEFAULT 0          -- desnormalizado: suma de estrellas recibidas en este grupo
  joined_at TIMESTAMP NOT NULL
  UNIQUE(group_id, user_id)

movies
  id BIGSERIAL PK
  tmdb_id BIGINT UNIQUE NOT NULL      -- caché local de TMDb
  title VARCHAR NOT NULL
  poster_url VARCHAR
  year INT

posts
  id BIGSERIAL PK
  group_id BIGINT FK -> groups(id)
  user_id BIGINT FK -> users(id)
  movie_id BIGINT FK -> movies(id)
  description VARCHAR(1000)
  avg_rating DOUBLE PRECISION DEFAULT 0   -- desnormalizado
  rating_count INT DEFAULT 0              -- desnormalizado
  created_at TIMESTAMP NOT NULL
  UNIQUE(group_id, user_id, movie_id)

ratings
  id BIGSERIAL PK
  post_id BIGINT FK -> posts(id)
  rater_user_id BIGINT FK -> users(id)
  stars SMALLINT CHECK (stars BETWEEN 1 AND 5)
  created_at TIMESTAMP NOT NULL
  UNIQUE(post_id, rater_user_id)
```

**Índices obligatorios desde el día uno:**
- `group_members(group_id, user_id)`
- `posts(group_id)`
- `ratings(post_id)`

### Notas de diseño del esquema
- `Post.avg_rating` y `Post.rating_count` existen porque calcular `AVG()` en caliente en cada listado de posts (que se renderiza constantemente) sería el cuello de botella más probable del sistema.
- `GroupMember.total_score` existe por la misma razón, aplicado al ranking.
- **La nota individual que dio un usuario a un post NO se duplica** en ningún sitio nuevo: se consulta directamente en `ratings` vía `(post_id, rater_user_id)`, que ya es único por constraint.

### Lógica de actualización incremental (crítica, vive en `RatingService`, dentro de una transacción)

```
al hacer upsert de Rating(post_id, rater_user_id, stars):

  si NO existía rating previo (INSERT):
    Post.rating_count += 1
    Post.avg_rating = ((avg_rating * (rating_count - 1)) + stars) / rating_count
    GroupMember.total_score += stars   (del autor del post, no del que puntúa)

  si YA existía rating previo con valor old_stars (UPDATE):
    Post.avg_rating = ((avg_rating * rating_count) - old_stars + stars) / rating_count
    GroupMember.total_score += (stars - old_stars)
    -- rating_count NO cambia en un update
```

Debe ejecutarse dentro de `@Transactional` para evitar desincronización entre `avg_rating`, `rating_count` y `total_score` si algo falla a mitad de camino.

---

## 5. Stack técnico

| Capa | Elección | Motivo |
|---|---|---|
| Backend | Java + Spring Boot | El desarrollador ya lo domina; no tiene sentido añadir curva de aprendizaje de lenguaje en un side project que además aspira a MVP |
| Persistencia | Spring Data JPA + Hibernate | Estándar de facto en Spring |
| Base de datos | PostgreSQL | Relacional, encaja con las relaciones fuertes del dominio (roles, unicidad de ratings, FKs) |
| Migraciones | Flyway | Control de esquema explícito y versionado; Hibernate configurado en `ddl-auto: validate`, nunca `update` |
| Auth | Spring Security + JWT (stateless) | Sin sesiones de servidor, preparado para un frontend SPA futuro separado |
| Build | Maven | Herramienta ya conocida por el desarrollador |
| Testing | JUnit + Mockito | Estándar Spring Boot |
| IDE | Visual Studio Code | Con "Extension Pack for Java" + "Spring Boot Extension Pack" |
| Entorno local de BD | Docker Compose (Postgres) | Reset de entorno limpio y reproducible |
| Catálogo de películas | API externa TMDb | Evita reconstruir una base de datos de películas desde cero |
| Frontend | Pendiente de decidir (candidato: React) | No es prioridad actual; se decidirá cuando el backend esté validado |
| Despliegue | Abierto — candidatos: Render (free tier, con cold starts), Railway (~5€/mes), Fly.io, VPS Hetzner (~4€/mes) | Presupuesto muy limitado; se acepta cold starts mientras es solo portfolio, pero se asume que validar un MVP con usuarios reales requerirá pagar un tier mínimo (cold starts matan la validación) |

**Advertencia registrada:** Spring Boot no es ligero en memoria (~300-500MB en reposo), lo cual es fricción real con los tiers gratuitos de hosting. Esto es una tensión conocida y aceptada, no un problema sin resolver — se pospone la decisión de pago hasta que el proyecto pase de portfolio a validación con usuarios reales.

---

## 6. Estructura de carpetas (monolito modular)

```
/src
  /modules
    /auth        -> registro, login, JWT
    /users        -> perfil de usuario
    /groups       -> CRUD de grupos, gestión de miembros/roles
    /movies       -> integración TMDb, caché local de películas
    /posts        -> subir película a un grupo, descripción
    /ratings      -> puntuar posts, disparar recálculo de score
    /ranking      -> lectura del ranking por grupo (lee total_score)
  /shared
    /db           -> conexión, migraciones
    /middleware   -> auth guard, validación de rol admin
  /jobs
    recalc-score.js  -> (conceptual; en la práctica es lógica transaccional en RatingService, no un job separado en esta fase)
```

Regla de módulo: **ningún módulo accede directamente a las tablas de otro módulo**; pasa siempre por el servicio correspondiente. Esto es lo que permitiría, en el futuro, extraer un módulo (p. ej. `ratings`) a un servicio independiente sin reescribir los demás.

---

## 7. Entidades JPA (resumen de decisiones de mapeo)

- Todas las relaciones `@ManyToOne` son **`FetchType.LAZY`** explícito (el default de Hibernate es EAGER, y dejarlo así generaría cargas innecesarias de objetos completos en cada consulta).
- **No se definen relaciones inversas `@OneToMany`** (ej. `User.posts`, `Group.members`) para evitar riesgo de N+1 queries al navegarlas sin cuidado; en su lugar, se usan queries directas en los repositories cuando se necesita ese listado.
- Las reglas de negocio (validaciones de estado, límites) no van en la entidad, solo en el `service`.

Entidades definidas: `User`, `Group`, `GroupMember` (enums `GroupRole {ADMIN, MEMBER}`, `MemberStatus {ACTIVE, REMOVED}`), `Movie`, `Post`, `Rating`.

---

## 8. Capa de seguridad

### Autenticación
- JWT stateless, sin roles/authorities globales embebidos en el token de Spring Security — el token solo identifica `userId`.
- `JwtAuthFilter` (OncePerRequestFilter) resuelve el `User` a partir del token y lo coloca como principal del `Authentication`.

### Autorización (contextual, por grupo)
- **No se usa `@PreAuthorize("hasRole(...)")`** porque el rol no es global, es por `groupId`.
- En su lugar, `GroupAuthorizationService` con métodos explícitos:
  - `requireActiveMember(groupId, userId)` → lanza `NotGroupMemberException` si no es miembro activo.
  - `requireAdmin(groupId, userId)` → lanza `InsufficientRoleException` si no es admin.
- Estas llamadas se hacen **al inicio de cada método de servicio** que toca un recurso de grupo — repetitivo a propósito, priorizando auditabilidad sobre abstracción (AOP/anotaciones custom quedó descartado para un proyecto en solitario, aunque es una alternativa válida si se prefiere menos repetición).
- La regla del "último admin" vive en `GroupMemberService.updateRole()`, protegida con `@Transactional` para evitar condiciones de carrera entre el conteo de admins y la actualización.

---

## 9. Endpoints de la API

```
Auth
  POST   /api/auth/register
  POST   /api/auth/login

Users
  GET    /api/users/me
  GET    /api/users/{id}

Groups
  POST   /api/groups
  GET    /api/groups                        (paginado)
  GET    /api/groups/{id}
  PATCH  /api/groups/{id}                    [admin]
  DELETE /api/groups/{id}                    [admin]

Miembros
  POST   /api/groups/{id}/invite             [admin]
  GET    /api/groups/{id}/members            (paginado)
  PATCH  /api/groups/{id}/members/{userId}   [admin] (bloquea si es el último admin)
  DELETE /api/groups/{id}/members/{userId}   [admin] (soft delete)

Movies
  GET    /api/movies/search?q={query}        (proxy a TMDb)

Posts
  POST   /api/groups/{groupId}/posts         (crea/reutiliza Movie, crea Post; 409 si duplicado)
  GET    /api/groups/{groupId}/posts         (paginado; incluye avgRating, ratingCount, myRating)
  GET    /api/groups/{groupId}/posts/{id}
  DELETE /api/groups/{groupId}/posts/{id}    [autor o admin]

Ratings
  POST   /api/posts/{postId}/ratings         (upsert; 403 si es su propio post)
  DELETE /api/posts/{postId}/ratings

Ranking
  GET    /api/groups/{groupId}/ranking       (paginado, ORDER BY total_score DESC)
```

**Todos los listados son paginados por defecto** (`@PageableDefault(size = 20)` + tope máximo global vía `spring.data.web.pageable.max-page-size`), para evitar que un cliente pida un dataset completo sin límite.

---

## 10. Modelo de errores

Formato de respuesta de error consistente, gestionado por un `@RestControllerAdvice` global (nunca se dejan escapar excepciones crudas de Hibernate/JPA al cliente):

```json
{
  "timestamp": "...",
  "status": 409,
  "error": "DUPLICATE_POST",
  "message": "...",
  "path": "/api/groups/4/posts"
}
```

| Excepción | HTTP |
|---|---|
| `DuplicatePostException` | 409 |
| `SelfRatingNotAllowedException` | 403 |
| `LastAdminException` | 409 |
| `NotGroupMemberException` | 403 |
| `InsufficientRoleException` | 403 |
| `ResourceNotFoundException` | 404 |
| `InvalidRatingValueException` | 400 |

---

## 11. DTOs principales

```java
record RegisterRequest(String email, String username, String password) {}
record LoginRequest(String email, String password) {}
record CreateGroupRequest(String name) {}
record InviteMemberRequest(String email) {}
record UpdateRoleRequest(GroupRole role) {}
record CreatePostRequest(Long tmdbId, String description) {}
record RateRequest(@Min(1) @Max(5) Integer stars) {}

record UserSummaryDto(Long id, String username) {}
record GroupDto(Long id, String name, Long ownerId, Instant createdAt) {}
record GroupMemberDto(Long userId, String username, GroupRole role, Integer totalScore) {}
record MovieDto(Long id, Long tmdbId, String title, String posterUrl, Integer year) {}
record PostDto(Long id, MovieDto movie, UserSummaryDto author, String description,
                Double avgRating, Integer ratingCount, Integer myRating, Instant createdAt) {}
record RankingEntryDto(Integer position, UserSummaryDto user, Integer totalScore) {}
record PageResponse<T>(List<T> content, int page, int size, long totalElements) {}
```

`PageResponse<T>` se usa como envoltorio único en **todos** los endpoints paginados, para que el frontend futuro maneje un solo formato de paginación.

---

## 12. Repositories (capa de persistencia — notas clave)

- `GroupMemberRepository.findByGroupIdAndStatusOrderByTotalScoreDesc(...)` resuelve el ranking con un `ORDER BY` directo sobre columna indexada — sin agregación en caliente, gracias a la desnormalización de `total_score`.
- `PostRepository.findPostsForGroup(...)` usa **projection DTO directamente en la query JPQL** (`SELECT new ...PostDto(...)`) con `LEFT JOIN Rating r ON r.post = p AND r.raterUser.id = :currentUserId`, para resolver `myRating` sin causar N+1 queries. (Nota de implementación: el constructor JPQL requiere campos individuales, no objetos de entidad completos — ajustar el DTO/constructor en el momento de implementar.)
- `MovieRepository.findByTmdbId(...)` soporta el patrón find-or-create al publicar una película.

---

## 13. Orden de desarrollo por fases (con criterio de "hecho" en cada una)

| Fase | Contenido | Criterio de completado |
|---|---|---|
| 0 | Esqueleto: proyecto Spring Boot, Docker Compose + Postgres, primera migración Flyway, endpoint `/api/health` | `curl` a `/api/health` responde `ok`; `\dt` en psql muestra las 6 tablas |
| 1 | Auth (register, login, JWT, filtro) | Registro + login + llamada autenticada funcionan de extremo a extremo |
| 2 | Grupos + membresía básica (sin roles avanzados ni soft delete todavía) | Crear grupo, invitar miembro, listar miembros funciona |
| 3 | Integración TMDb + caché de `Movie` | Búsqueda de películas y find-or-create funcionando aislado |
| 4 | Posts (sin ratings) | Publicar película con descripción y listarla, con constraint de duplicado activo |
| 5 | Ratings + recálculo transaccional (fase más delicada) | Upsert de rating actualiza correctamente `avgRating`/`ratingCount`/`totalScore`, incluyendo el caso de edición de nota ya dada |
| 6 | Ranking | Endpoint de ranking leyendo `total_score` ya actualizado por la fase 5 |
| 7 | Roles avanzados: cambio de rol, expulsión con soft delete, regla del último admin | Reglas de la sección 3 verificadas con casos límite |
| 8 | Manejo de errores global + tests de los servicios críticos (`RatingService`, `GroupMemberService`) | `@RestControllerAdvice` activo; tests cubriendo cálculo incremental y regla de último admin |

**Fuera de alcance deliberado en estas fases:** frontend, despliegue a producción, documentación OpenAPI/Swagger. Se abordan solo después de tener el backend funcional local completo, para evitar diluir el progreso en varios frentes a la vez.

**Nota de proceso:** el tiempo semanal disponible del desarrollador no está definido con precisión ("mañanas entre semana y fines de semana", sin cuantificar horas). Se recomendó no fijar fechas de calendario sobre las fases hasta tener 1-2 semanas reales de referencia.

---

## 14. Estado actual del proyecto

- [x] Producto definido y decisiones de alcance cerradas
- [x] Esquema de base de datos diseñado
- [x] Stack técnico decidido y confirmado
- [x] Entidades JPA diseñadas
- [x] Capa de seguridad diseñada (JWT + autorización contextual)
- [x] Endpoints de API especificados
- [x] Repositories diseñados
- [x] Plan de desarrollo por fases definido
- [ ] Fase 0 (esqueleto del proyecto) — en curso, pasos detallados entregados
- [ ] Fases 1-8 — pendientes de implementación
