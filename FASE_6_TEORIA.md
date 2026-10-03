# Fase 6 — Teoría: conceptos nuevos respecto a las Fases 1-5

Este documento recoge **solo** los conceptos de programación que aparecen por primera vez en la Fase 6 (ranking por grupo), comparando el código de la Fase 6 (commit `073c740`) contra el de la Fase 5 (`ce608ff`) y las fases anteriores.

Esta ha sido, con diferencia, la fase más pequeña del proyecto: todo el trabajo "difícil" (mantener `total_score` correcto) ya estaba hecho y verificado desde la Fase 5. No se repiten aquí: `Pageable`/`Page`/`PageableDefault`/`PageResponse<T>` como mecanismo general (Fase 2), proyecciones JPQL con `SELECT NEW` (Fases 2 y 4), la autorización contextual (`requireActiveMember`), ni las técnicas básicas de Mockito ya vistas (`@Mock`, `@InjectMocks`, `when/thenReturn`, `verify`).

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. `Pageable#getOffset()`: la posición absoluta del primer elemento de una página

**Qué es.** Un método de la interfaz `Pageable` que devuelve cuántos elementos hay **antes** del primero de la página actual, contando desde el principio de todo el conjunto de datos (no solo desde el principio de la página). Se calcula como `número_de_página × tamaño_de_página`.

**Para qué sirve.** Hasta ahora, `Pageable` solo se usaba para pasárselo tal cual a un repositorio y, con el resultado (`Page<T>`), leer `getNumber()`/`getSize()`/`getTotalElements()` para rellenar `PageResponse`. Esta fase necesita algo distinto: saber, para el primer elemento de la página 2 (con tamaño 20), que en realidad es el elemento número 21 de la lista completa — ese es justo el dato que da `getOffset()`.

**Por qué se ha usado en este proyecto.** El `position` de un `RankingEntryDto` (1º, 2º, 3º puesto...) es un concepto **global**: el primer miembro de la página 2 no es "la posición 1 de esa página", es la posición 21 del ranking completo del grupo. Sin `getOffset()`, el servicio solo sabría en qué posición *dentro de la página* está cada miembro, no su puesto real.

**Cómo funciona conceptualmente.** Es aritmética simple (`page * size`), pero expuesta como método para no tener que recalcularla a mano cada vez ni arriesgarse a hacerlo mal si cambia, por ejemplo, de dónde viene el número de página.

**Ejemplo aislado:**

```java
Pageable pageable = PageRequest.of(2, 10); // página 2 (0-indexada), 10 por página
pageable.getOffset(); // 20 -> el primer elemento de esta página es el 21º de la lista completa
```

**Ejemplo en el proyecto** ([`RankingService.java`](src/main/java/com/sharebox/sharebox_api/modules/ranking/RankingService.java)):

```java
List<GroupMember> members = page.getContent();
long offset = pageable.getOffset();

List<RankingEntryDto> content = IntStream.range(0, members.size())
        .mapToObj(i -> toDto(members.get(i), (int) (offset + i + 1)))
        .toList();
```

---

## 2. `IntStream.range(...).mapToObj(...)`: transformar una lista cuando hace falta el índice

**Qué es.** Una forma de recorrer una lista con `Stream` cuando la transformación de cada elemento necesita, además del elemento en sí, **su posición** dentro de la lista — algo que `lista.stream().map(...)` no ofrece directamente, porque solo te da cada elemento, nunca su índice.

**Para qué sirve.** `IntStream.range(0, n)` genera la secuencia de índices `0, 1, 2, ..., n-1`; `.mapToObj(i -> ...)` convierte cada índice en el objeto que haga falta, normalmente combinando `lista.get(i)` con el propio `i`.

**Por qué se ha usado en este proyecto.** Es la primera vez que una transformación necesita el índice: todos los `.stream().map(...)` anteriores del proyecto (por ejemplo, `MovieService.search` en la Fase 3, mapeando cada resultado de TMDb a un `MovieDto`) solo necesitaban el valor de cada elemento, nunca su posición. Aquí, `position` depende exactamente de "qué índice ocupa este miembro dentro de la página" (sumado al offset del concepto 1).

**Cómo funciona conceptualmente.** `IntStream` es una variante de `Stream` especializada en `int` primitivos (evita autoboxing innecesario al trabajar con números). `.range(inicio, finExclusivo)` genera el rango de índices; `.mapToObj(...)` es el paso que convierte cada `int` del stream en un objeto (`Object`/genérico), igual que `.map(...)` haría en un `Stream<T>` normal.

**Ejemplo aislado:**

```java
List<String> nombres = List.of("Ana", "Bea", "Carla");

List<String> conPosicion = IntStream.range(0, nombres.size())
        .mapToObj(i -> (i + 1) + ". " + nombres.get(i))
        .toList();
// ["1. Ana", "2. Bea", "3. Carla"]
```

**Ejemplo en el proyecto** (el mismo fragmento del concepto 1, con el foco puesto ahora en el propio `IntStream`):

```java
List<RankingEntryDto> content = IntStream.range(0, members.size())
        .mapToObj(i -> toDto(members.get(i), (int) (offset + i + 1)))
        .toList();
```

---

## 3. `JOIN FETCH` en JPQL: cargar una relación `LAZY` como parte de la misma consulta

**Qué cambia respecto a fases anteriores.** Las consultas JPQL de las Fases 2 y 4 (`GroupMemberRepository.findMembers`, `PostRepository.findPostRowsForGroup`) resolvían el problema de N+1 con `SELECT NEW ...DTO(...)`: construían un DTO plano directamente desde la consulta, navegando relaciones (`m.user.username`) sin necesidad de cargar nunca la entidad `User` completa. Esta fase introduce una alternativa distinta para el mismo problema: `JOIN FETCH`.

**Qué es.** `JOIN FETCH` le pide a Hibernate que, en la misma consulta SQL, traiga también los datos de una relación `@ManyToOne`/`@OneToOne` marcada como `LAZY`, y que **inicialice el proxy** con esos datos — de modo que, cuando el código Java llame a `member.getUser().getUsername()`, el dato ya esté en memoria y no dispare una segunda consulta.

**Por qué se ha elegido aquí, en vez de repetir el patrón `SELECT NEW` de antes.** Las fases anteriores necesitaban un DTO con una forma muy concreta y poco más. Aquí, en cambio, el servicio necesita trabajar con la entidad `GroupMember` completa un momento (para poder calcular `position` fuera de la consulta, combinando cada fila con su índice — concepto 1 y 2), así que devolver las entidades reales con `JOIN FETCH` resulta más simple que inventar una fila intermedia solo para volver a reensamblarla enseguida.

**Cómo funciona conceptualmente.** Una consulta `JOIN` normal (sin `FETCH`) solo serviría para **filtrar o relacionar** en la cláusula `WHERE`, sin traer datos extra al resultado. `JOIN FETCH` sí los trae, y los asocia automáticamente a cada entidad del `SELECT`. Es importante que la relación aquí sea `@ManyToOne` (un `GroupMember` tiene exactamente un `User`): con un `@ManyToOne`, `JOIN FETCH` nunca multiplica el número de filas, así que combinarlo con paginación (`LIMIT`/`OFFSET`) sigue siendo seguro y preciso — a diferencia de lo que ocurriría con un `JOIN FETCH` sobre una colección (`@OneToMany`), donde cada fila padre podría repetirse una vez por cada hijo y la paginación dejaría de ser fiable (un problema conocido de Hibernate, mencionado como advertencia explícita en su documentación).

**Ejemplo aislado:**

```java
@Query("SELECT c FROM Comentario c JOIN FETCH c.autor WHERE c.publicacionId = :id")
List<Comentario> findConAutor(@Param("id") Long publicacionId);
// c.getAutor().getNombre() no dispara ninguna consulta adicional
```

**Ejemplo en el proyecto** ([`GroupMemberRepository.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMemberRepository.java)):

```java
@Query("""
        SELECT m FROM GroupMember m
        JOIN FETCH m.user
        WHERE m.group.id = :groupId AND m.status = :status
        ORDER BY m.totalScore DESC, m.id ASC
        """)
Page<GroupMember> findByGroupIdAndStatusOrderByTotalScoreDesc(
        @Param("groupId") Long groupId, @Param("status") MemberStatus status, Pageable pageable);
```

---

## 4. Orden determinista en una consulta paginada: por qué un único criterio de orden no siempre basta

**Qué es.** Cuando una columna de ordenación (`total_score`, en este caso) puede repetirse entre varias filas, `ORDER BY total_score DESC` por sí solo no garantiza que esas filas empatadas salgan siempre en el mismo orden relativo entre sí — la base de datos puede devolverlas en cualquier orden interno no documentado, y ese orden podría incluso variar entre una ejecución y la siguiente de la misma consulta.

**Para qué sirve añadir un segundo criterio.** Con paginación de por medio, un orden no determinista es un problema real, no solo estético: si dos miembros empatados a puntuación cambian de orden relativo entre la consulta que trae la página 1 y la que trae la página 2, es posible que uno de ellos aparezca en **las dos páginas**, o que otro no aparezca en **ninguna** — porque cada consulta de página es, en el fondo, una consulta independiente que confía en que el orden completo del conjunto sea estable entre una llamada y la siguiente.

**Por qué se ha usado en este proyecto.** Es la primera consulta paginada del proyecto cuya columna de orden (`total_score`) puede repetirse fácilmente entre miembros distintos — las anteriores ordenaban por una marca temporal (`createdAt`, `joinedAt`) prácticamente única por fila. Añadir `m.id ASC` como segundo criterio garantiza que, aunque dos miembros tengan el mismo `total_score`, su orden relativo sea siempre el mismo en cualquier ejecución.

**Cómo funciona conceptualmente.** SQL evalúa los criterios de `ORDER BY` en el orden en que se escriben: primero ordena por `total_score DESC`; entre filas con el mismo valor, usa `id ASC` para decidir el orden. Como `id` es una clave primaria (siempre única), el resultado final queda completamente determinado, sin ninguna ambigüedad posible.

**Ejemplo aislado:**

```sql
-- Sin desempate: el orden entre empatados no está garantizado entre llamadas
SELECT * FROM empleados ORDER BY antiguedad_anios DESC;

-- Con desempate: resultado 100% reproducible, página a página
SELECT * FROM empleados ORDER BY antiguedad_anios DESC, id ASC;
```

**Ejemplo en el proyecto** (el mismo fragmento del concepto 3, con el foco puesto ahora en el `ORDER BY`):

```java
ORDER BY m.totalScore DESC, m.id ASC
```

---

## 5. Testear código que depende de `Page<T>` sin una base de datos real

**Qué es.** Hasta ahora, ningún test unitario del proyecto necesitaba simular el valor de retorno de un método que devuelve `Page<T>` (los métodos de listado paginados de Grupos/Posts se verificaron siempre manualmente, en caliente, porque su única lógica propia era "delegar en el repositorio y envolver el resultado"). `RankingService` sí tiene lógica propia que vale la pena testear de forma aislada — el cálculo de `position` — así que hace falta poder construir un `Page<T>` de mentira.

**Para qué sirven `PageImpl` y `PageRequest`.** `Page` y `Pageable` son **interfaces**; no se pueden instanciar directamente con `new`. Spring Data ofrece implementaciones concretas pensadas exactamente para esto: `PageRequest.of(pagina, tamaño)` crea un `Pageable` de prueba, y `new PageImpl<>(contenido, pageable, totalDeElementos)` crea un `Page<T>` de prueba con el contenido que se quiera, sin tocar ninguna base de datos.

**Un acompañante útil: `assertThat(coleccion).extracting("propiedad")` de AssertJ.** Para comprobar que las posiciones de una lista de `RankingEntryDto` son `[1, 2]`, en vez de escribir un bucle manual o `.stream().map(RankingEntryDto::position).toList()`, AssertJ permite extraer esa propiedad de cada elemento de la colección en una sola línea y comparar el resultado directamente.

**Por qué se ha usado en este proyecto.** Permite comprobar, sin arrancar Spring ni tocar Postgres, que `RankingService` calcula bien `position` tanto en la primera página (empieza en 1) como en una página posterior (continúa desde el offset correcto) — exactamente lo que pedía el criterio de esta fase ("límites de paginación").

**Ejemplo aislado:**

```java
Pageable pageable = PageRequest.of(1, 2); // página 2 (índice 1), tamaño 2
Page<String> pagina = new PageImpl<>(List.of("tercero", "cuarto"), pageable, 10);

pagina.getNumber();        // 1
pagina.getTotalElements(); // 10
```

**Ejemplo en el proyecto** ([`RankingServiceTest.java`](src/test/java/com/sharebox/sharebox_api/modules/ranking/RankingServiceTest.java)):

```java
Pageable pageable = PageRequest.of(1, 2); // offset = 2
Page<GroupMember> page = new PageImpl<>(
        List.of(memberWithScore(3L, "carla", 10), memberWithScore(4L, "dani", 5)),
        pageable, 5);

when(groupMemberRepository.findByGroupIdAndStatusOrderByTotalScoreDesc(10L, MemberStatus.ACTIVE, pageable))
        .thenReturn(page);

var response = rankingService.getRanking(10L, 99L, pageable);

assertThat(response.content()).extracting("position").containsExactly(3, 4);
```

---

## Resumen de conceptos nuevos

1. `Pageable#getOffset()`: la posición absoluta del primer elemento de una página dentro del conjunto completo, necesaria para calcular un `position` que es global, no relativo a la página.
2. `IntStream.range(...).mapToObj(...)`: la forma idiomática de transformar una lista cuando la transformación necesita el índice de cada elemento, no solo su valor.
3. `JOIN FETCH` en JPQL: cargar una relación `LAZY` dentro de la misma consulta devolviendo entidades completas, como alternativa a la proyección `SELECT NEW` cuando el servicio necesita trabajar con la entidad en sí (y por qué es seguro con paginación al tratarse de una relación `@ManyToOne`, no una colección).
4. Orden determinista en una consulta paginada: por qué `ORDER BY` necesita un criterio de desempate único (`id`) cuando la columna principal de orden puede repetirse, para que la paginación no duplique ni se salte filas entre páginas.
5. Testear código que depende de `Page<T>`/`Pageable` sin base de datos real, con `PageImpl`/`PageRequest`, y `assertThat(...).extracting(...)` de AssertJ para comprobar una propiedad en cada elemento de una colección.
