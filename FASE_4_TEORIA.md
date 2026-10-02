# Fase 4 — Teoría: conceptos nuevos respecto a las Fases 1, 2 y 3

Este documento recoge **solo** los conceptos de programación que aparecen por primera vez en la Fase 4 (publicar películas en un grupo, sin ratings todavía), comparando el código de la Fase 4 (commit `16b4f68`) contra el de la Fase 3 (`799173f`), la Fase 2 (`5bb63fd`) y la Fase 1 (`7249569`).

No se repiten aquí conceptos ya cubiertos: entidades JPA y relaciones `@ManyToOne(LAZY)` (`Post` tiene tres, pero es el mismo mecanismo que `GroupMember` ya usó con dos), Bean Validation (`@NotNull` aquí es la misma Bean Validation de la Fase 1, solo que aplicada a un `Long` en vez de a un `String` — por eso es `@NotNull` y no `@NotBlank`, que es específico de texto), la jerarquía `ApiException`, `@Transactional`, la autorización contextual básica (`requireActiveMember`/`requireAdmin`), paginación con `Pageable`/`Page`, `PageResponse<T>`, comprobación proactiva de duplicados antes de un `save()` (ya visto en `AuthService` y `GroupMemberService`), records *package-private* como técnica general (ya introducida en la Fase 3 para los DTOs de TMDb — aquí se reutiliza con otro propósito, que es justamente el concepto 4 de este documento), ni las técnicas básicas de Mockito/AssertJ ya vistas (`@Mock`, `@InjectMocks`, `when/thenReturn`, `verify`, `assertThatThrownBy`).

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. Mockito: la familia `do...()` para simular que un colaborador *void* lanza una excepción

**Qué es.** Mockito tiene dos estilos de sintaxis para programar el comportamiento de un mock: `when(mock.metodo()).thenReturn(valor)` / `.thenThrow(excepcion)`, y una familia alternativa que empieza por el verbo (`doReturn(...).when(mock).metodo()`, `doThrow(...).when(mock).metodo()`, `doNothing()...`, `doAnswer(...)...`).

**Para qué sirve.** El estilo `when(mock.metodo()).thenThrow(...)` necesita **llamar de verdad** al método del mock para poder encadenar `.thenThrow(...)` sobre su resultado. Eso funciona perfectamente si el método devuelve algo (un `Optional`, un `boolean`...), pero es **imposible de compilar** si el método es `void`: no hay ningún valor de retorno sobre el que encadenar nada. Para ese caso existe la familia `do...()`, que invierte el orden: primero declaras qué debe pasar (`doThrow(nuevaExcepcion())`), y luego dices sobre qué mock y qué método (`.when(mock).metodoVoid(...)`).

**Por qué se ha usado en este proyecto.** Es la primera vez que un test necesita que un **colaborador mockeado cuyo método es `void`** (`GroupAuthorizationService.requireActiveMember`/`requireAdmin`, ambos sin valor de retorno) lance una excepción para simular "este usuario no tiene permiso", en vez de limitarse a no hacer nada (el comportamiento por defecto de un mock `void`, que es justo lo que bastaba en los tests de la Fase 2 para el camino feliz).

**Cómo funciona conceptualmente.** `doThrow(new MiExcepcion()).when(mock).metodo(argumentos)` configura: "la próxima vez que se llame a `metodo(argumentos)` sobre `mock`, en vez de ejecutar su comportamiento normal (que en un mock es no hacer nada), lanza esta excepción".

**Ejemplo aislado:**

```java
interface Validador {
    void validar(String dato); // void: no se puede usar when(...).thenThrow(...)
}

@Test
void siElValidadorRechaza_elServicioPropagaLaExcepcion() {
    Validador validador = mock(Validador.class);
    doThrow(new IllegalArgumentException("dato inválido")).when(validador).validar("malo");

    assertThatThrownBy(() -> validador.validar("malo"))
            .isInstanceOf(IllegalArgumentException.class);
}
```

**Ejemplo en el proyecto** ([`PostServiceTest.java`](src/test/java/com/sharebox/sharebox_api/modules/posts/PostServiceTest.java)):

```java
@Test
void create_siNoEsMiembroActivo_lanzaExcepcionYNoLlegaATmdb() {
    User author = userWithId(1L, "ana");
    doThrow(new NotGroupMemberException("no eres miembro"))
            .when(groupAuthorizationService).requireActiveMember(10L, 1L);

    assertThatThrownBy(() -> postService.create(10L, new CreatePostRequest(603L, "Genial"), author))
            .isInstanceOf(NotGroupMemberException.class);

    verify(movieService, never()).findOrCreateByTmdbId(any());
}
```

---

## 2. `Optional#filter(...)`: validar que un recurso encontrado pertenece al contexto esperado

**Qué es.** Un método de `Optional<T>` que recibe un predicado (una condición): si el `Optional` tiene un valor y ese valor **cumple** la condición, el `Optional` sigue teniéndolo; si el valor **no** la cumple (o si el `Optional` ya estaba vacío), el resultado es un `Optional` vacío.

**Para qué sirve.** Encadenar una comprobación adicional sobre un valor que ya has obtenido, sin salir del estilo "funcional" de `Optional` (evitando un `if` anidado con una variable mutable).

**Por qué se ha usado en este proyecto.** `DELETE /api/groups/{groupId}/posts/{id}` recibe **dos** identificadores en la URL. `postRepository.findById(id)` encuentra el post por su id *sin importar a qué grupo pertenezca* — un post con `id=50` podría existir, pero pertenecer al grupo 7, no al grupo 3 que aparece en la URL. Sin esta comprobación, alguien podría borrar (o, en una fase futura, leer) un post usando la URL de un grupo distinto al que realmente pertenece, simplemente porque conoce su id. El `.filter(...)` obliga a que, además de existir, el post **pertenezca al `groupId` de la URL**; si no, se trata exactamente igual que si no existiera (`404`, no un `403` ni un `200` con datos de otro grupo).

**Cómo funciona conceptualmente.** Es el mismo patrón que `Optional.map(...)`, pero en vez de transformar el valor, lo mantiene igual o lo descarta según una condición booleana — es el equivalente, para un `Optional`, de un `.filter(...)` sobre un `Stream`.

**Ejemplo aislado:**

```java
Optional<Pedido> pedido = pedidoRepository.findById(id)
        .filter(p -> p.getClienteId().equals(clienteIdDeLaSesion));
// si el pedido existe pero es de OTRO cliente, "pedido" queda vacío igualmente
```

**Ejemplo en el proyecto** ([`PostService.java`](src/main/java/com/sharebox/sharebox_api/modules/posts/PostService.java)):

```java
Post post = postRepository.findById(postId)
        .filter(p -> p.getGroup().getId().equals(groupId))
        .orElseThrow(() -> new ResourceNotFoundException(
                "No existe ningún post con id " + postId + " en el grupo " + groupId));
```

---

## 3. Autorización combinada: por propiedad del recurso ("soy el autor") y por rol ("o soy admin")

**Qué es.** Hasta ahora, cada operación de grupo exigía **una sola** condición de autorización: o ser miembro activo, o ser admin. `DELETE .../posts/{id}` (*"[autor o admin]"*, según la Sección 9 de la spec) es la primera operación del proyecto que permite la acción si se cumple **cualquiera de dos condiciones distintas**, y esas dos condiciones son de naturaleza distinta:
- **Autorización por propiedad** ("eres dueño de este recurso en concreto"): una comprobación ad-hoc, sin pasar por `GroupAuthorizationService`, porque no depende del rol en el grupo sino de si `post.getAuthor()` es quien hace la petición.
- **Autorización por rol** ("tienes un rol con privilegios en este grupo"): la misma `requireAdmin` ya usada en la Fase 2.

**Para qué sirve.** Modelar reglas de negocio del tipo "puedes hacer esto si es tuyo, o si tienes autoridad sobre ello", muy habitual en aplicaciones con contenido generado por usuarios (editar/borrar tu propio comentario, o que lo haga un moderador).

**Por qué se ha usado en este proyecto.** Es el primer endpoint cuya regla de autorización no es "un solo chequeo", sino una combinación lógica de dos. El orden importa por eficiencia: se comprueba primero la condición más barata (comparar dos ids ya cargados en memoria) y solo si falla se llama a `requireAdmin` (que sí necesita consultar la base de datos).

**Cómo funciona conceptualmente.** No es una anotación ni un método especial de Spring: es, simplemente, una condición `if` que decide si hace falta invocar o no al servicio de autorización — el patrón de autorización contextual explícita de la Sección 8 de la spec sigue aplicándose, solo que aquí se combina con una condición adicional escrita a mano.

**Ejemplo aislado:**

```java
void borrarComentario(Comentario comentario, Long usuarioActualId) {
    boolean esAutor = comentario.getAutorId().equals(usuarioActualId);
    if (!esAutor) {
        moderacionService.requireModerador(usuarioActualId); // lanza si tampoco es moderador
    }
    comentarioRepository.delete(comentario);
}
```

**Ejemplo en el proyecto** ([`PostService.java`](src/main/java/com/sharebox/sharebox_api/modules/posts/PostService.java)):

```java
@Transactional
public void delete(Long groupId, Long postId, Long currentUserId) {
    groupAuthorizationService.requireActiveMember(groupId, currentUserId);

    Post post = postRepository.findById(postId)
            .filter(p -> p.getGroup().getId().equals(groupId))
            .orElseThrow(() -> new ResourceNotFoundException(/* ... */));

    if (!post.getAuthor().getId().equals(currentUserId)) {
        groupAuthorizationService.requireAdmin(groupId, currentUserId);
    }

    postRepository.delete(post);
}
```

---

## 4. Proyección JPQL plana + reensamblado a un DTO anidado, conservando la paginación con `Page<T>.map(...)`

Esto **amplía** la técnica de proyecciones JPQL con `SELECT NEW` ya vista en `FASE_2_TEORIA.md` (sección 9, `GroupMemberRepository.findMembers`). Allí no hizo falta ningún paso adicional porque `GroupMemberDto`/`GroupDto` son DTOs **planos** (todos sus campos son tipos simples). Lo nuevo en esta fase es qué hacer cuando el DTO final **no** es plano.

**Qué cambia respecto a la Fase 2.** `PostDto` contiene un `MovieDto movie` y un `UserSummaryDto author` como campos — son objetos, no valores simples. Una expresión `SELECT NEW PostDto(...)` directa no puede construirlos, porque el constructor de una proyección JPQL solo admite los campos individuales que vienen de columnas de la consulta (`p.movie.title`, por ejemplo), no "constrúyeme un `MovieDto` entero aquí dentro". La propia Sección 12 de `PROJECT_SPEC.md` ya avisaba de esto: *"el constructor JPQL requiere campos individuales, no objetos de entidad completos — ajustar el DTO/constructor en el momento de implementar"*.

**La solución aplicada, en dos piezas:**

1. **`PostRow`**: un `record` intermedio, *package-private* (la misma técnica de visibilidad de la Fase 3, aplicada aquí no para aislar una API externa sino para aislar un detalle de persistencia interno), con todos los campos **planos** que hacen falta para construir después tanto el `MovieDto` como el `UserSummaryDto`. La consulta JPQL construye `PostRow` directamente con `JOIN`s implícitos sobre `p.movie` y `p.author` (exactamente igual que en la Fase 2: una sola consulta SQL, sin N+1).
2. **Reensamblado en `PostService`**: un método privado `toDto(PostRow row)` coge esa fila plana y construye el `PostDto` final, anidando dentro un `MovieDto` y un `UserSummaryDto` recién creados con los datos de la fila.

**El tercer ingrediente, para que esto funcione con paginación:** `postRepository.findPostRowsForGroup(...)` devuelve `Page<PostRow>`, pero el método de servicio necesita devolver `PageResponse<PostDto>`. `Page<T>` (de Spring Data) tiene un método `.map(Function<T, R>)` que aplica una transformación a cada elemento del contenido **sin perder** los metadatos de la página (número de página, tamaño, total de elementos) — es el mismo concepto que `Stream.map()` o `Optional.map()` (concepto 2 de este documento), aplicado a `Page`.

**Ejemplo aislado** (la misma situación, con pedidos y líneas de pedido):

```java
record LineaPlana(Long pedidoId, String clienteNombre, String productoNombre, int cantidad) { }

record PedidoDto(Long id, ClienteDto cliente, List<ProductoDto> productos) { }

Page<LineaPlana> filas = pedidoRepository.findLineasPlanas(pageable); // 1 sola consulta con JOIN
Page<PedidoDto> pedidos = filas.map(fila -> construirPedidoDtoDesde(fila)); // reensamblado, misma paginación
```

**Ejemplo en el proyecto:**

La proyección, en [`PostRepository.java`](src/main/java/com/sharebox/sharebox_api/modules/posts/PostRepository.java):

```java
@Query("""
        SELECT new com.sharebox.sharebox_api.modules.posts.PostRow(
            p.id, p.movie.id, p.movie.tmdbId, p.movie.title, p.movie.posterUrl, p.movie.year,
            p.author.id, p.author.username, p.description, p.avgRating, p.ratingCount, p.createdAt)
        FROM Post p
        WHERE p.group.id = :groupId
        ORDER BY p.createdAt DESC
        """)
Page<PostRow> findPostRowsForGroup(@Param("groupId") Long groupId, Pageable pageable);
```

El reensamblado y el `Page.map(...)`, en [`PostService.java`](src/main/java/com/sharebox/sharebox_api/modules/posts/PostService.java):

```java
public PageResponse<PostDto> listForGroup(Long groupId, Long currentUserId, Pageable pageable) {
    groupAuthorizationService.requireActiveMember(groupId, currentUserId);
    return PageResponse.from(postRepository.findPostRowsForGroup(groupId, pageable).map(this::toDto));
}

private PostDto toDto(PostRow row) {
    MovieDto movie = new MovieDto(row.movieId(), row.movieTmdbId(), row.movieTitle(), row.moviePosterUrl(), row.movieYear());
    UserSummaryDto author = new UserSummaryDto(row.authorId(), row.authorUsername());
    return new PostDto(row.postId(), movie, author, row.description(), row.avgRating(), row.ratingCount(), null, row.createdAt());
}
```

(El `null` en la penúltima posición es `myRating`: siempre nulo en esta fase, porque `Rating` todavía no existe — llegará en la Fase 5.)

---

## Resumen de conceptos nuevos

1. Mockito: la familia `do...()` (`doThrow(...).when(mock).metodoVoid(...)`) para simular que un colaborador mockeado con un método `void` lanza una excepción, cuando `when(...).thenThrow(...)` no es sintácticamente posible.
2. `Optional#filter(...)`: descartar un valor ya encontrado si no cumple una condición adicional — usado para comprobar que un post realmente pertenece al grupo indicado en la URL antes de operar sobre él.
3. Autorización combinada por propiedad del recurso ("soy el autor") **o** por rol ("soy admin"): la primera regla de autorización del proyecto que no es un único chequeo, sino la combinación de una condición ad-hoc y una llamada condicional a `GroupAuthorizationService`.
4. Proyección JPQL plana reensamblada a un DTO anidado (`PostRow` → `PostDto` con `MovieDto`/`UserSummaryDto` dentro), conservando la paginación con `Page<T>.map(...)` — la ampliación necesaria de la técnica de `SELECT NEW` de la Fase 2 para cuando el DTO final no es plano.
