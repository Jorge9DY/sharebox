# Fase 2 — Teoría: conceptos nuevos respecto a la Fase 1

Este documento recoge **solo** los conceptos de programación que aparecen por primera vez en la Fase 2 (grupos y membresía básica), comparando el código de la Fase 2 (commit `5bb63fd`) contra el código de la Fase 1 (commit `7249569`). Si algo ya existía en la Fase 1 (entidades JPA básicas, DTOs como `record`, validación con Bean Validation, `@Service`/inyección por constructor, la jerarquía de excepciones `ApiException`, `@RestControllerAdvice`, Spring Security con JWT, o los tests con JUnit 5 + Mockito + AssertJ en su forma básica) **no se repite aquí**.

Está ordenado de los conceptos más básicos a los más avanzados, para que puedas estudiarlo progresivamente.

---

## 1. Enums persistidos con `@Enumerated(EnumType.STRING)`

**Qué es.** Una forma de decirle a Hibernate cómo convertir un `enum` de Java (un tipo con un conjunto fijo y cerrado de valores posibles) a algo que una base de datos relacional pueda guardar, y viceversa.

**Para qué sirve.** Los enums expresan en el propio sistema de tipos de Java que un campo solo puede tomar un número limitado de valores (por ejemplo, el rol de un miembro solo puede ser `ADMIN` o `MEMBER`). Esto evita errores como escribir `"admin"` en minúscula en un sitio y `"Admin"` en otro: el compilador no te deja escribir nada que no sea `GroupRole.ADMIN` o `GroupRole.MEMBER`.

**Por qué se ha usado en este proyecto.** La migración de la Fase 0 ya definía las columnas `role` y `status` de `group_members` como `VARCHAR` con una restricción `CHECK (role IN ('ADMIN','MEMBER'))`. En la Fase 2 necesitábamos, por primera vez, mapear esas columnas desde una entidad JPA, y un `enum` es la forma idiomática de representar en Java un valor con un conjunto cerrado de opciones.

**Cómo funciona conceptualmente.** `@Enumerated` tiene dos modos:
- `EnumType.ORDINAL` (el valor por defecto si no pones nada): guarda la **posición** del valor en el enum (0, 1, 2...). Es frágil: si alguien reordena los valores del enum, los datos antiguos en la base de datos pasan a significar otra cosa sin que nada avise del error.
- `EnumType.STRING`: guarda el **nombre textual** del valor (`"ADMIN"`, `"MEMBER"`). Es más verboso en disco, pero es seguro ante reordenaciones y, además, es legible directamente si miras la tabla con `psql`.

Por eso en este proyecto usamos siempre `EnumType.STRING`.

**Ejemplo aislado:**

```java
public enum Color {
    ROJO, VERDE, AZUL
}

@Entity
class Coche {
    @Enumerated(EnumType.STRING)
    private Color color; // en la base de datos se guarda literalmente "ROJO", "VERDE" o "AZUL"
}
```

**Ejemplo en el proyecto** ([`GroupRole.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupRole.java) y su uso en [`GroupMember.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMember.java)):

```java
public enum GroupRole {
    ADMIN, MEMBER
}
```

```java
@Enumerated(EnumType.STRING)
@Column(nullable = false)
private GroupRole role;
```

---

## 2. Relaciones entre entidades con `@ManyToOne(fetch = FetchType.LAZY)`

**Qué es.** La forma en que JPA/Hibernate modela una clave foránea (`FOREIGN KEY`) de la base de datos como una **relación de objetos** entre dos entidades, en vez de como un simple número (`Long`).

**Para qué sirve.** La tabla `group_members` tiene una columna `group_id BIGINT`. En lugar de modelar eso en la entidad `GroupMember` como `private Long groupId`, JPA permite modelarlo como `private Group group`, de modo que en el código puedes navegar `member.getGroup().getName()` directamente, y Hibernate se encarga de traducirlo a la columna `group_id` por debajo.

**Por qué se ha usado en este proyecto.** La Fase 1 solo tenía la entidad `User`, que no referenciaba a ninguna otra entidad: no había ninguna relación que modelar. La Fase 2 introduce `Group` (que referencia a `User` como propietario) y `GroupMember` (que referencia tanto a `Group` como a `User`), así que es la primera vez que aparece este tipo de relación en el proyecto. Esto es exactamente lo que anuncia la Sección 7 de `PROJECT_SPEC.md`: *"Todas las relaciones `@ManyToOne` son `FetchType.LAZY` explícito"*.

**Cómo funciona conceptualmente.**
- `@ManyToOne` dice "muchos registros de esta entidad pueden apuntar al mismo registro de la entidad relacionada" (muchos `GroupMember` pueden pertenecer al mismo `Group`).
- `@JoinColumn(name = "group_id")` le dice a Hibernate el nombre exacto de la columna FK en la tabla.
- `fetch = FetchType.LAZY` es la parte más importante conceptualmente: le dice a Hibernate que **no cargue el objeto `Group` completo de la base de datos hasta que alguien llame explícitamente a `getGroup()`** (o a uno de sus campos). Si no se indicara nada, el valor por defecto de Hibernate para `@ManyToOne` es `EAGER` (carga inmediata), lo que significaría que cada vez que cargas un `GroupMember` para, por ejemplo, listar miembros, Hibernate traería también el `Group` entero y el `User` entero asociados, aunque no los necesites. Con `LAZY`, Hibernate en su lugar coloca un **proxy** (un objeto "promesa" que solo ejecuta la consulta real a la base de datos la primera vez que accedes a un dato real de dentro).
- Nota de diseño explícita en la spec: **no se definen relaciones inversas `@OneToMany`** (por ejemplo, `Group` no tiene una lista `List<GroupMember> members`). Esto es deliberado: navegar una colección `@OneToMany` sin cuidado es una causa muy común del problema de N+1 consultas. En su lugar, cuando se necesita "todos los miembros de un grupo", se hace una consulta explícita desde el repositorio (como verás en el concepto 9, más abajo).

**Ejemplo aislado:**

```java
@Entity
class Pedido {
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cliente_id")
    private Cliente cliente; // no se consulta la tabla "cliente" hasta que se llame a pedido.getCliente().getNombre(), por ejemplo
}
```

**Ejemplo en el proyecto** ([`Group.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/Group.java)):

```java
@ManyToOne(fetch = FetchType.LAZY)
@JoinColumn(name = "owner_id", nullable = false)
private User owner;
```

Y en [`GroupMember.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMember.java), con dos relaciones en la misma entidad:

```java
@ManyToOne(fetch = FetchType.LAZY)
@JoinColumn(name = "group_id", nullable = false)
private Group group;

@ManyToOne(fetch = FetchType.LAZY)
@JoinColumn(name = "user_id", nullable = false)
private User user;
```

---

## 3. `@Transactional`: atomicidad multi-operación y *dirty checking*

**Qué es.** Una anotación de Spring que envuelve un método en una **transacción de base de datos**: o se aplican todos los cambios que hace ese método, o no se aplica ninguno.

**Para qué sirve.** Evitar estados intermedios inconsistentes cuando una sola operación de negocio implica varios pasos sobre la base de datos.

**Por qué se ha usado en este proyecto.** En la Fase 1, cada método de `AuthService` hacía como mucho **una sola** escritura (`userRepository.save(user)`), y Spring Data ya envuelve cada llamada a `save()` en su propia transacción automáticamente — no hacía falta `@Transactional` explícito. En la Fase 2, `GroupService.create()` hace **dos** escrituras relacionadas: crear el `Group` y crear el `GroupMember` que convierte al creador en `ADMIN`. Si el servidor se cayera justo entre esas dos escrituras, sin `@Transactional` te quedarías con un grupo huérfano sin ningún administrador. Con `@Transactional`, si la segunda escritura fallara, la primera también se deshace (*rollback*).

**Cómo funciona conceptualmente.** Spring envuelve el método en un *proxy*: al entrar en el método se abre una transacción de base de datos; si el método termina normalmente, se hace `COMMIT`; si lanza una excepción no comprobada (como nuestras `ApiException`), se hace `ROLLBACK` de **todo** lo que el método había hecho hasta ese punto.

Hay un segundo efecto, más sutil, que usamos en `GroupService.rename()`: dentro de una transacción, si cargas una entidad gestionada (por ejemplo, con `findById`) y simplemente modificas uno de sus campos con un método como `group.rename(...)`, **no hace falta llamar a `groupRepository.save(group)`**. Hibernate recuerda el estado con el que cargó la entidad y, al hacer `COMMIT`, compara ese estado contra el estado actual del objeto en memoria; si detecta una diferencia, genera automáticamente el `UPDATE` necesario. Esto se llama ***dirty checking*** ("comprobación de lo que está sucio/modificado").

**Ejemplo aislado:**

```java
@Transactional
public void transferir(Long origenId, Long destinoId, int cantidad) {
    Cuenta origen = cuentaRepository.findById(origenId).orElseThrow();
    Cuenta destino = cuentaRepository.findById(destinoId).orElseThrow();
    origen.retirar(cantidad);   // solo modifica el objeto en memoria
    destino.ingresar(cantidad); // solo modifica el objeto en memoria
    // no hace falta llamar a save(): al terminar la transacción,
    // Hibernate detecta que ambos objetos cambiaron y genera los dos UPDATE.
    // Si "ingresar" lanzara una excepción, el "retirar" también se deshace.
}
```

**Ejemplo en el proyecto** ([`GroupService.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupService.java)):

```java
@Transactional
public GroupDto create(CreateGroupRequest request, User owner) {
    Group group = groupRepository.save(new Group(request.name(), owner));
    groupMemberRepository.save(new GroupMember(group, owner, GroupRole.ADMIN));
    return toDto(group);
}
```

```java
@Transactional
public GroupDto rename(Long groupId, UpdateGroupRequest request, Long currentUserId) {
    groupAuthorizationService.requireAdmin(groupId, currentUserId);
    Group group = findGroupOrThrow(groupId);
    group.rename(request.name()); // sin llamar a save(): dirty checking hace el UPDATE
    return toDto(group);
}
```

---

## 4. Autorización contextual como patrón (no como anotación de framework)

**Qué es.** Un concepto de **arquitectura de seguridad**, no una clase concreta de Spring: la diferencia entre **autenticación** ("¿quién eres?", resuelto en la Fase 1 con el JWT) y **autorización** ("¿qué puedes hacer *aquí*?", introducido ahora en la Fase 2).

**Para qué sirve.** Decidir si un usuario autenticado tiene permiso para una acción concreta sobre un recurso concreto.

**Por qué se ha usado en este proyecto (y por qué de esta forma en concreto).** Spring Security ofrece una forma muy conocida de autorizar: anotar un método con `@PreAuthorize("hasRole('ADMIN')")`, comprobando un *rol global* que viaja dentro del token. Pero en este proyecto el rol **no es global**: un mismo usuario puede ser `ADMIN` en el grupo 3 y `MEMBER` en el grupo 7 al mismo tiempo. Ese rol no puede vivir en el JWT (el token se emite una vez en el login y sería absurdo reemitirlo cada vez que cambias de rol en un grupo distinto). La solución, documentada en la Sección 8 de la spec, es no usar `@PreAuthorize` y en su lugar consultar la tabla `group_members` en el momento de cada petición, a través de un servicio dedicado: `GroupAuthorizationService`.

**Cómo funciona conceptualmente.** El servicio expone dos métodos que no devuelven nada (`void`): si la condición no se cumple, **lanzan una excepción** (`NotGroupMemberException` o `InsufficientRoleException`, ambas ya convertidas a HTTP 403 por el `GlobalExceptionHandler` de la Fase 1). Si no lanzan nada, el código que las llamó puede continuar con normalidad. Cada método de servicio que toca un grupo empieza llamando a una de ellas — es repetitivo a propósito (la spec lo señala explícitamente: se prioriza que cualquiera pueda leer el código y ver inmediatamente qué regla de autorización aplica, en vez de ocultarlo detrás de una anotación "mágica").

**Ejemplo aislado** (la misma idea, fuera de este proyecto, en un sistema de documentos compartidos):

```java
void requireCanEdit(Long documentoId, Long userId) {
    boolean puedeEditar = permisoRepository.existsByDocumentoIdAndUserIdAndNivel(documentoId, userId, Nivel.EDITOR);
    if (!puedeEditar) {
        throw new SinPermisoException("No puedes editar este documento");
    }
}
```

**Ejemplo en el proyecto** ([`GroupAuthorizationService.java`](src/main/java/com/sharebox/sharebox_api/shared/security/GroupAuthorizationService.java)):

```java
public void requireAdmin(Long groupId, Long userId) {
    GroupMember membership = groupMemberRepository.findByGroupIdAndUserIdAndStatus(groupId, userId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new NotGroupMemberException("El usuario " + userId + " no es miembro activo del grupo " + groupId));

    if (membership.getRole() != GroupRole.ADMIN) {
        throw new InsufficientRoleException("El usuario " + userId + " no es administrador del grupo " + groupId);
    }
}
```

Y su uso al principio de un método de negocio, en [`GroupMemberService.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMemberService.java):

```java
@Transactional
public GroupMemberDto invite(Long groupId, InviteMemberRequest request, Long currentUserId) {
    groupAuthorizationService.requireAdmin(groupId, currentUserId); // <- primera línea del método, a propósito
    // ... resto de la lógica de invitar
}
```

---

## 5. Paginación con Spring Data (`Pageable`, `Page<T>`, `@PageableDefault`)

**Qué es.** Un mecanismo para pedir "solo un trozo" de una colección de resultados (por ejemplo, los miembros 1-20 de un grupo, no los 10.000 de golpe), junto con metadatos sobre cuántos hay en total.

**Para qué sirve.** Evitar que un cliente pueda pedir, sin límite, un listado que crezca indefinidamente (todos los grupos de todos los usuarios, todos los miembros de un grupo con 50.000 personas...), lo cual sería un problema de rendimiento y, en el peor caso, una forma trivial de tumbar el servidor.

**Por qué se ha usado en este proyecto.** Ningún endpoint de la Fase 1 devolvía una lista (`register`, `login` y `/me` devuelven un único objeto). `GET /api/groups` y `GET /api/groups/{id}/members` son los primeros endpoints de listado del proyecto, y la spec exige explícitamente que *todos* los listados sean paginados por defecto.

**Cómo funciona conceptualmente.**
- `Pageable` es un objeto que representa "qué página quiero y de qué tamaño" (número de página, tamaño de página, orden). Spring MVC sabe construirlo automáticamente a partir de parámetros de query string como `?page=0&size=20` sin que tengas que parsear nada a mano.
- `@PageableDefault(size = 20)` fija el valor que se usa si el cliente no especifica nada.
- `spring.data.web.pageable.max-page-size` (en `application.yml`) es un tope **global**: aunque un cliente pida `?size=100000`, Spring lo recorta a ese máximo.
- Un repositorio de Spring Data puede declarar un método que reciba un `Pageable` y devuelva un `Page<T>`: Spring Data genera automáticamente, por debajo, **dos** consultas SQL: una para traer los resultados de esa página (con `LIMIT`/`OFFSET`) y otra para contar el total de filas que existirían sin paginar (necesaria para calcular cuántas páginas hay en total).

**Ejemplo aislado:**

```java
public interface LibroRepository extends JpaRepository<Libro, Long> {
    Page<Libro> findByAutor(String autor, Pageable pageable);
}

@GetMapping("/libros")
public Page<Libro> listar(@PageableDefault(size = 20) Pageable pageable) {
    return libroRepository.findByAutor("Cervantes", pageable);
}
// GET /libros?page=1&size=10 -> segunda página, 10 resultados por página
```

**Ejemplo en el proyecto** ([`GroupController.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupController.java)):

```java
@GetMapping
public PageResponse<GroupDto> list(@AuthenticationPrincipal User currentUser,
                                    @PageableDefault(size = 20) Pageable pageable) {
    return groupService.listForMember(currentUser.getId(), pageable);
}
```

Y en `application.yml`:

```yaml
spring:
  data:
    web:
      pageable:
        max-page-size: 100
```

---

## 6. Tipos genéricos de Java aplicados a un DTO: `PageResponse<T>`

**Qué es.** Un *record* genérico: una clase (o, en este caso, un `record`) que se parametriza con un tipo `T` que no se fija hasta el momento de usarla (`PageResponse<GroupDto>`, `PageResponse<GroupMemberDto>`, etc.).

**Para qué sirve.** Escribir **una sola vez** la forma de "una respuesta paginada" y reutilizarla para cualquier tipo de contenido, sin duplicar la misma clase (`GroupPageResponse`, `GroupMemberPageResponse`...) por cada DTO que algún día se quiera paginar.

**Por qué se ha usado en este proyecto.** Todos los DTOs de la Fase 1 eran concretos (`AuthResponseDto`, `UserSummaryDto`...), sin ningún parámetro de tipo. La Sección 11 de la spec define explícitamente `PageResponse<T>` como el envoltorio único para *todos* los listados paginados de la API, precisamente para que cualquier cliente futuro (un frontend, por ejemplo) solo tenga que aprender a leer un formato de paginación, sin importar qué está paginando.

**Cómo funciona conceptualmente.** `<T>` es una variable de tipo: se "rellena" con un tipo concreto en el momento de declarar una variable o el tipo de retorno de un método (`PageResponse<GroupDto>`). El compilador comprueba que, por ejemplo, `content()` solo pueda contener objetos `GroupDto` en ese caso concreto, dándote seguridad de tipos sin tener que escribir una clase distinta por cada caso.

También se usa un **método estático genérico** (`from`) como *fábrica*: convierte el `Page<T>` que devuelve Spring Data (que expone detalles internos de Spring Data que no queremos filtrar en el contrato público de la API) en nuestro propio `PageResponse<T>`, con exactamente los cuatro campos que la spec quiere exponer.

**Ejemplo aislado:**

```java
public record Caja<T>(T contenido) {
}

Caja<String> cajaDeTexto = new Caja<>("hola");
Caja<Integer> cajaDeNumero = new Caja<>(42);
// la misma clase Caja sirve para cualquier tipo de contenido
```

**Ejemplo en el proyecto** ([`PageResponse.java`](src/main/java/com/sharebox/sharebox_api/shared/web/PageResponse.java)):

```java
public record PageResponse<T>(List<T> content, int page, int size, long totalElements) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
    }
}
```

Uso concreto en [`GroupService.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupService.java):

```java
public PageResponse<GroupDto> listForMember(Long userId, Pageable pageable) {
    return PageResponse.from(groupRepository.findGroupsForMember(userId, pageable));
}
```

---

## 7. Verbos HTTP adicionales y códigos de respuesta: `@PatchMapping`, `@DeleteMapping` y `204 No Content`

**Qué es.** Hasta la Fase 1 solo habíamos usado `@PostMapping` (crear/accionar) y `@GetMapping` (leer). La Fase 2 introduce `@PatchMapping` (actualización parcial) y `@DeleteMapping` (eliminación), junto con el uso explícito de `ResponseEntity` para controlar el código de estado HTTP devuelto.

**Para qué sirve.** Seguir las convenciones REST estándar: `PATCH` comunica "actualiza parcialmente este recurso" (frente a `PUT`, que tradicionalmente implica reemplazarlo entero), y `DELETE` comunica "elimina este recurso". El código **`204 No Content`** es la respuesta convencional para una operación que tuvo éxito pero no tiene nada que devolver en el cuerpo (no tiene sentido devolver el objeto que acabas de borrar).

**Por qué se ha usado en este proyecto.** `PATCH /api/groups/{id}` (renombrar) y `DELETE /api/groups/{id}` (borrar) son, respectivamente, el primer endpoint de actualización parcial y el primer endpoint de borrado de todo el proyecto.

**Cómo funciona conceptualmente.** `@PatchMapping`/`@DeleteMapping` son, igual que `@GetMapping`/`@PostMapping`, azúcar sintáctico sobre `@RequestMapping(method = ...)`: le dicen a Spring MVC a qué verbo HTTP debe responder ese método. `ResponseEntity<Void>` permite construir una respuesta indicando explícitamente el código de estado (en vez de que Spring infiera un `200 OK` por defecto, como hace cuando el método simplemente devuelve un DTO).

**Ejemplo aislado:**

```java
@DeleteMapping("/tareas/{id}")
public ResponseEntity<Void> borrar(@PathVariable Long id) {
    tareaService.borrar(id);
    return ResponseEntity.noContent().build(); // 204, sin cuerpo
}
```

**Ejemplo en el proyecto** ([`GroupController.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupController.java)):

```java
@PatchMapping("/{id}")
public GroupDto rename(@PathVariable Long id, @Valid @RequestBody UpdateGroupRequest request,
                        @AuthenticationPrincipal User currentUser) {
    return groupService.rename(id, request, currentUser.getId());
}

@DeleteMapping("/{id}")
public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal User currentUser) {
    groupService.delete(id, currentUser.getId());
    return ResponseEntity.noContent().build();
}
```

---

## 8. Verificación de comportamiento con Mockito: `verify()` + `ArgumentCaptor`, y `assertThatCode` de AssertJ

**Qué es.** Dos técnicas de test que van un paso más allá de lo que se usó en la Fase 1.

En la Fase 1 (`AuthServiceTest`), los tests eran puramente de **estado**: se llamaba al método y se comprobaba el valor que devolvía (`assertThat(response.token()).isEqualTo(...)`). En la Fase 2 (`GroupServiceTest`), además comprobamos **cómo** se usó uno de los mocks, no solo el valor de retorno.

- **`verify(mock).metodo(...)`**: comprueba que un método concreto de un mock fue efectivamente llamado (y, opcionalmente, cuántas veces). Antes solo usábamos `when(mock.metodo(...)).thenReturn(...)` para *programar* una respuesta falsa; `verify` sirve para *comprobar una llamada* a posteriori.
- **`ArgumentCaptor<T>`**: un "cazador" que, en el momento en que se verifica una llamada, captura el objeto real que se le pasó como argumento, para poder hacer aserciones sobre su contenido interno.
- **`assertThatCode(() -> ...).doesNotThrowAnyException()`** (AssertJ): la forma idiomática de afirmar "este código no debe lanzar ninguna excepción", usada en `GroupAuthorizationServiceTest` para comprobar el camino feliz de un método que no devuelve nada (`void`) — con un método `void`, no hay ningún valor de retorno que comprobar con `assertThat(...)`, así que lo único que se puede afirmar es que no explotó.

**Para qué sirve.** `GroupService.create()` no devuelve el `GroupMember` que crea (solo devuelve el `GroupDto` del grupo), así que la única forma de comprobar "el creador queda como `ADMIN`" es inspeccionar qué objeto se le pasó a `groupMemberRepository.save(...)`.

**Por qué se ha usado en este proyecto.** Es la primera vez que un test necesita afirmar algo sobre un *efecto secundario* (una llamada a un repositorio) en lugar de sobre el valor devuelto directamente por el método bajo prueba.

**Ejemplo aislado:**

```java
@Test
void alCrearPedido_seEnviaNotificacion() {
    pedidoService.crear(datosPedido);

    ArgumentCaptor<Notificacion> captor = ArgumentCaptor.forClass(Notificacion.class);
    verify(notificacionService).enviar(captor.capture());

    assertThat(captor.getValue().getAsunto()).isEqualTo("Pedido confirmado");
}
```

**Ejemplo en el proyecto** ([`GroupServiceTest.java`](src/test/java/com/sharebox/sharebox_api/modules/groups/GroupServiceTest.java)):

```java
ArgumentCaptor<GroupMember> memberCaptor = ArgumentCaptor.forClass(GroupMember.class);
verify(groupMemberRepository).save(memberCaptor.capture());
assertThat(memberCaptor.getValue().getRole()).isEqualTo(GroupRole.ADMIN);
assertThat(memberCaptor.getValue().getUser()).isEqualTo(owner);
```

Y `assertThatCode` en [`GroupAuthorizationServiceTest.java`](src/test/java/com/sharebox/sharebox_api/shared/security/GroupAuthorizationServiceTest.java):

```java
assertThatCode(() -> groupAuthorizationService.requireActiveMember(1L, 2L)).doesNotThrowAnyException();
```

---

## 9. JPQL con `@Query` y proyecciones DTO (`SELECT NEW ...`) para evitar N+1

**Qué es.** JPQL (*Java Persistence Query Language*) es un lenguaje de consultas parecido a SQL, pero que en lugar de operar sobre tablas y columnas opera sobre **entidades y sus campos** (se escribe `FROM GroupMember gm`, no `FROM group_members`). `@Query` permite escribir una consulta JPQL a mano en un método de un repositorio de Spring Data, en vez de dejar que Spring Data la genere automáticamente a partir del nombre del método.

**Para qué sirve.** Los repositorios de la Fase 1 (`UserRepository`) solo necesitaban **consultas derivadas** (`findByEmail`, `existsByUsername`): Spring Data es capaz de generar la consulta SQL completa con solo leer el nombre del método. Eso funciona bien para condiciones simples, pero no permite controlar *qué forma tiene exactamente el resultado*. En la Fase 2 necesitamos, por primera vez, listar `GroupMemberDto` (que incluye `username`, un dato que vive en la tabla `users`, no en `group_members`) sin caer en el problema de **N+1 consultas**.

**Por qué se ha usado en este proyecto.** Si `GroupMemberRepository.findMembers` devolviera entidades `GroupMember` tal cual (en vez de DTOs), y luego el código llamara a `member.getUser().getUsername()` por cada fila de la página para construir el DTO, cada una de esas llamadas dispararía (debido al `FetchType.LAZY` del concepto 2) **una consulta SQL adicional** para cargar ese `User` en concreto. Para una página de 20 miembros, eso son 1 consulta para traer los miembros + 20 consultas más para traer cada usuario = 21 consultas, en vez de 1. Este patrón —muy fácil de introducir sin darse cuenta al combinar relaciones `LAZY` con bucles— es el célebre **problema de N+1 consultas**, y es precisamente lo que la Sección 12 de la spec pide evitar explícitamente con `SELECT new ...DTO(...)`.

**Cómo funciona conceptualmente.** La sintaxis `SELECT new com.paquete.MiDto(campo1, campo2, ...) FROM Entidad e JOIN e.otraEntidad o WHERE ...` le pide a Hibernate que construya el `MiDto` **directamente en la base de datos, en una sola consulta SQL con un `JOIN`**, seleccionando solo las columnas necesarias (no las entidades completas) y pasándolas al constructor del DTO fila a fila. Como el DTO se construye desde el resultado plano de una única consulta, nunca se dispara la carga perezosa de ninguna relación: no hay segunda consulta que ejecutar.

**Ejemplo aislado:**

```java
public interface PedidoRepository extends JpaRepository<Pedido, Long> {

    @Query("""
            SELECT new com.tienda.ResumenPedidoDto(p.id, p.cliente.nombre, p.total)
            FROM Pedido p
            WHERE p.cliente.id = :clienteId
            """)
    List<ResumenPedidoDto> resumenPorCliente(@Param("clienteId") Long clienteId);
    // una sola consulta SQL con JOIN a "clientes", en vez de cargar cada Pedido
    // y luego acceder a pedido.getCliente().getNombre() uno por uno
}
```

**Ejemplo en el proyecto** ([`GroupMemberRepository.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMemberRepository.java)):

```java
@Query("""
        SELECT new com.sharebox.sharebox_api.modules.groups.GroupMemberDto(m.user.id, m.user.username, m.role, m.totalScore)
        FROM GroupMember m
        WHERE m.group.id = :groupId AND m.status = com.sharebox.sharebox_api.modules.groups.MemberStatus.ACTIVE
        ORDER BY m.joinedAt ASC
        """)
Page<GroupMemberDto> findMembers(@Param("groupId") Long groupId, Pageable pageable);
```

Y la misma técnica en [`GroupRepository.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupRepository.java), esta vez haciendo un `JOIN` explícito entre dos entidades para resolver "los grupos de un usuario" a partir de su membresía:

```java
@Query("""
        SELECT new com.sharebox.sharebox_api.modules.groups.GroupDto(g.id, g.name, g.owner.id, g.createdAt)
        FROM GroupMember gm
        JOIN gm.group g
        WHERE gm.user.id = :userId AND gm.status = com.sharebox.sharebox_api.modules.groups.MemberStatus.ACTIVE
        ORDER BY g.createdAt DESC
        """)
Page<GroupDto> findGroupsForMember(@Param("userId") Long userId, Pageable pageable);
```

---

## Resumen de conceptos nuevos

1. Enums persistidos con `@Enumerated(EnumType.STRING)` (frente a `ORDINAL`).
2. Relaciones `@ManyToOne(fetch = FetchType.LAZY)` + `@JoinColumn`, y la decisión de no modelar `@OneToMany` inversos.
3. `@Transactional`: atomicidad de varias escrituras y *dirty checking* (actualizar sin llamar a `save()`).
4. Autorización contextual como patrón arquitectónico (`GroupAuthorizationService`), frente a roles globales con `@PreAuthorize`.
5. Paginación con Spring Data: `Pageable`, `Page<T>`, `@PageableDefault`, `spring.data.web.pageable.max-page-size`.
6. Tipos genéricos de Java en un DTO (`PageResponse<T>`) y un método de fábrica estático genérico (`from`).
7. Verbos HTTP adicionales (`@PatchMapping`, `@DeleteMapping`) y control explícito del código de respuesta (`ResponseEntity`, `204 No Content`).
8. Verificación de comportamiento en tests: `verify()` + `ArgumentCaptor` de Mockito, y `assertThatCode(...).doesNotThrowAnyException()` de AssertJ.
9. JPQL con `@Query` y proyecciones DTO (`SELECT NEW ...`) para resolver listados con `JOIN` en una sola consulta y evitar el problema de N+1.
