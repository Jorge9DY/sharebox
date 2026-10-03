# Fase 5 — Teoría: conceptos nuevos respecto a las Fases 1-4

Este documento recoge **solo** los conceptos de programación que aparecen por primera vez en la Fase 5 (ratings y recálculo transaccional — la fase que la propia spec marca como "la más delicada"), comparando el código de la Fase 5 (commit `ce608ff`) contra el de la Fase 4 (`16b4f68`) y las fases anteriores.

No se repiten aquí: entidades JPA y relaciones `@ManyToOne(LAZY)`, `@Transactional` como mecanismo básico (ya cubierto en la Fase 2, y ampliado en la Fase 3 para una llamada de red), la jerarquía `ApiException`, Bean Validation (`@NotNull`/`@Min`/`@Max` ya se vieron en Fases 1 y 4), comprobación proactiva antes de una operación (ya visto para duplicados en Auth/Groups/Posts), *dirty checking* como mecanismo general (Fase 2), proyecciones JPQL con `LEFT JOIN` (Fase 4, ampliada aquí solo con una columna más), ni las técnicas básicas de Mockito/AssertJ ya vistas.

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. `Short` como tipo Java para una columna `SMALLINT`

**Qué es.** Postgres tiene varios tipos enteros: `SMALLINT` (2 bytes, rango aproximado ±32.000), `INTEGER` (4 bytes) y `BIGINT` (8 bytes). La migración de la Fase 0 declaró `ratings.stars` como `SMALLINT` porque solo necesita guardar números del 1 al 5. Java tiene un tipo entero equivalente de 2 bytes: `short` (su versión primitiva) y `Short` (su versión *wrapper*, la que usan los campos de una entidad JPA, que pueden ser `null`).

**Para qué sirve usarlo aquí en concreto.** Hacer que el tipo de la columna y el tipo del campo Java coincidan en tamaño, no solo "funcionen".

**Por qué se ha usado en este proyecto.** Es la primera columna del esquema que es `SMALLINT` en vez de `BIGINT`/`INTEGER`/`VARCHAR`. Con `ddl-auto: validate` (Fase 0), Hibernate no crea la tabla, pero sí **comprueba** al arrancar que el tipo de cada campo de la entidad es compatible con el tipo real de la columna. Usar `Integer` en vez de `Short` probablemente también habría funcionado (Hibernate es relativamente permisivo aquí), pero `Short` es la correspondencia exacta y evita cualquier duda — y, como ya nos pasó con el starter de `RestClient` en la Fase 3, cuando hay una duda de este tipo, lo correcto es comprobarlo en caliente en vez de asumir: por eso el primer paso de esta fase, antes de escribir ningún test, fue arrancar el test de contexto para confirmar que Hibernate validaba la entidad `Rating` sin errores.

**Cómo funciona conceptualmente.** Al arrancar, Hibernate lee los metadatos reales de cada columna de la base de datos (tipo, longitud, si admite `NULL`...) y los compara contra lo que la entidad declara. Si no coinciden de forma incompatible, falla el arranque con un error de validación de esquema — igual que ya vimos que podía fallar el arranque por un bean que falta (Fase 3), aquí el arranque también actúa como una red de seguridad para detectar un mapeo incorrecto.

**Ejemplo aislado:**

```java
// Columna SQL: "prioridad SMALLINT NOT NULL"
@Column(nullable = false)
private Short prioridad; // correspondencia exacta de tamaño con SMALLINT
```

**Ejemplo en el proyecto** ([`Rating.java`](src/main/java/com/sharebox/sharebox_api/modules/ratings/Rating.java)):

```java
@Column(nullable = false)
private Short stars;
```

---

## 2. El patrón "upsert" en código de aplicación: dos caminos según el estado previo

**Qué es.** "Upsert" (*update* + *insert*) es el nombre habitual para una operación que inserta una fila nueva si no existe, o actualiza la que ya existe si la encuentra — exactamente lo que pide la Sección 3 de la spec: *"¿Se puede editar una puntuación ya dada? Sí"*.

**Para qué sirve.** Modelar, con una sola llamada desde el cliente (`POST /api/posts/{postId}/ratings`), tanto "puntuar por primera vez" como "cambiar mi puntuación", sin obligar al cliente a saber de antemano cuál de las dos situaciones es la suya.

**Por qué se ha usado en este proyecto (y por qué así, no con SQL nativo).** Postgres tiene su propio mecanismo de upsert a nivel de SQL (`INSERT ... ON CONFLICT (post_id, rater_user_id) DO UPDATE ...`), pero aquí cada una de las dos ramas necesita hacer **más cosas que un simple guardado**: recalcular `avg_rating` con una fórmula distinta según el caso, y ajustar `total_score` de una fila de **otra** tabla (`group_members`). Eso son varias operaciones relacionadas con lógica de negocio, no una sola sentencia SQL — y la Sección 2 de la spec es explícita en que "las reglas de negocio viven en la capa de servicio, nunca en SQL embebido ni en la entidad". Por eso el upsert se resuelve con una comprobación explícita (`ratingRepository.findByPostIdAndRaterUserId(...)`) y dos métodos privados independientes, cada uno con su propia fórmula.

**Cómo funciona conceptualmente.** Es, en esencia, un `if/else` sobre si una consulta previa encontró algo (`Optional.isPresent()`): "si ya existe, actualiza y ajusta la diferencia; si no existe, inserta y suma el valor completo". La claridad de tener dos métodos con nombres distintos (`insertNewRating`/`updateExistingRating`) importa especialmente aquí porque, como avisa la propia spec, esta es la fase donde más fácil es introducir un error sutil si se mezclan las dos fórmulas.

**Ejemplo aislado:**

```java
void guardarPreferencia(Long usuarioId, String clave, String valor) {
    Optional<Preferencia> existente = preferenciaRepository.findByUsuarioIdAndClave(usuarioId, clave);
    if (existente.isPresent()) {
        existente.get().actualizarValor(valor); // UPDATE
    } else {
        preferenciaRepository.save(new Preferencia(usuarioId, clave, valor)); // INSERT
    }
}
```

**Ejemplo en el proyecto** ([`RatingService.java`](src/main/java/com/sharebox/sharebox_api/modules/ratings/RatingService.java)):

```java
Optional<Rating> existingRating = ratingRepository.findByPostIdAndRaterUserId(postId, rater.getId());

if (existingRating.isPresent()) {
    updateExistingRating(post, authorMembership, existingRating.get(), stars);
} else {
    insertNewRating(post, authorMembership, rater, stars);
}
```

---

## 3. La fórmula de la media incremental (mantener un promedio sin recalcular desde cero)

**Qué es.** Una técnica para mantener actualizado el valor de una media aritmética cuando cambian sus datos de origen, **sin volver a sumar y dividir todos los valores desde el principio** cada vez.

**Para qué sirve.** `Post.avg_rating` podría, en teoría, calcularse en cualquier momento con `SELECT AVG(stars) FROM ratings WHERE post_id = ?`. La Sección 2 de la spec explica por qué no se hace así: *"calcular AVG() en caliente en cada listado de posts... sería el cuello de botella más probable del sistema"*. La alternativa es guardar el resultado ya calculado (`avg_rating`, desnormalizado) y, cada vez que cambia una puntuación, actualizarlo con una fórmula que solo necesita el valor **anterior**, no todas las puntuaciones individuales.

**Por qué es distinta la fórmula de insertar y la de actualizar.** La clave está en qué representa matemáticamente `avg_rating * rating_count`: es la **suma total** de todas las estrellas dadas hasta ahora (una media, multiplicada por cuántos valores la componen, siempre reconstruye la suma). A partir de ahí:
- **Insertar** una puntuación nueva: la suma total crece en `+stars`, y el número de puntuaciones crece en `+1`. `nueva_media = (suma_anterior + stars) / (count_anterior + 1)`.
- **Editar** una puntuación ya existente: la suma total pierde el valor viejo y gana el nuevo (`-old_stars +stars`), pero el número de puntuaciones **no cambia** (sigue siendo la misma persona puntuando, no una persona más). `nueva_media = (suma_anterior - old_stars + stars) / count_anterior`.
- **Borrar** una puntuación (caso no descrito explícitamente en la Sección 4 de la spec, resuelto por simetría en esta fase): la suma pierde ese valor y el contador baja en 1. Si el contador llega a 0, la media se fija en `0` directamente, porque dividir entre 0 no está definido — es el mismo motivo por el que `Post` nace con `avg_rating = 0` cuando todavía no tiene ninguna puntuación.

Nota sobre precisión: como `avg_rating` se recalcula sumando y restando en `double` muchas veces en vez de recalcularse desde los datos originales, en teoría podría acumular un error de redondeo de punto flotante minúsculo tras miles de ediciones sobre el mismo post. Para el rango de esta aplicación (1 a 5 estrellas, grupos pequeños) es un efecto despreciable, pero es la razón por la que, en sistemas de mayor escala, a veces se prefiere guardar la **suma** en vez de la media directamente.

**Ejemplo aislado** (la misma técnica, con el gasto medio de un grupo de amigos):

```java
double nuevaMediaAlAnadir(double mediaActual, int cantidadActual, double nuevoGasto) {
    double sumaActual = mediaActual * cantidadActual;
    return (sumaActual + nuevoGasto) / (cantidadActual + 1);
}
```

**Ejemplo en el proyecto**, los tres casos ([`RatingService.java`](src/main/java/com/sharebox/sharebox_api/modules/ratings/RatingService.java)):

```java
// INSERT
int newCount = post.getRatingCount() + 1;
double newAvg = ((post.getAvgRating() * post.getRatingCount()) + stars) / newCount;

// UPDATE
int ratingCount = post.getRatingCount();
double newAvg = ((post.getAvgRating() * ratingCount) - oldStars + newStars) / ratingCount;

// DELETE
int newCount = oldCount - 1;
double newAvg = newCount == 0 ? 0.0 : ((post.getAvgRating() * oldCount) - rating.getStars()) / newCount;
```

---

## 4. Condición de carrera en un patrón "leer, calcular en memoria, escribir"

**Qué es.** Una condición de carrera (*race condition*) ocurre cuando el resultado correcto de una operación depende de que nada más interfiera entre el momento en que lees un dato y el momento en que escribes el resultado calculado a partir de él — y dos peticiones concurrentes pueden intercalarse exactamente en ese hueco.

**Para qué sirve entenderlo aquí.** `RatingService.rate()` sigue el patrón "leer `avg_rating`/`rating_count` actuales → calcular el nuevo valor en Java → escribirlo" dentro de una transacción. `@Transactional` garantiza **atomicidad** (o se aplican todos los cambios de la transacción, o ninguno) pero, al nivel de aislamiento por defecto que usa esta aplicación (`READ_COMMITTED` — visible literalmente en los logs de arranque de Hibernate: *"Isolation level: READ_COMMITTED [default READ_COMMITTED]"*), **no impide** que dos transacciones lean el mismo valor de partida antes de que ninguna de las dos haya escrito todavía.

**Por qué es relevante señalarlo (sin "arreglarlo" en esta fase).** Imagina dos usuarios puntuando el mismo post en el mismo instante: ambas transacciones leen `rating_count = 2`, cada una calcula su propio `rating_count = 3` de forma independiente y la segunda en escribir **pisa** el resultado de la primera, perdiendo una de las dos puntuaciones en el cálculo final (aunque ambas filas de `Rating` sí queden guardadas correctamente, porque esas sí son inserciones independientes sin conflicto). Es una limitación real, no corregida en esta fase porque añadir bloqueo explícito (`SELECT ... FOR UPDATE`, o una columna de versión con `@Version` para bloqueo optimista) es complejidad adicional no justificada todavía para un proyecto con muy poca concurrencia real — coherente con el principio de la Sección 2 de la spec de no construir infraestructura que el riesgo actual no necesita. Vale la pena conocer la limitación aunque no se resuelva ahora.

**Ejemplo aislado** (la misma clase de problema, con un contador de visitas):

```java
// Sin proteccion: dos peticiones simultaneas pueden leer el mismo "contador actual"
// y la segunda escritura pisa el incremento de la primera.
int actual = contador.getVisitas();     // ambas peticiones leen, p.ej., 10
contador.setVisitas(actual + 1);        // ambas calculan 11 y escriben 11 -> se pierde una visita
```

**Dónde se ve expuesto en el proyecto** ([`RatingService.java`](src/main/java/com/sharebox/sharebox_api/modules/ratings/RatingService.java) — el propio patrón descrito, no una solución):

```java
private void insertNewRating(Post post, GroupMember authorMembership, User rater, short stars) {
    ratingRepository.save(new Rating(post, rater, stars));

    int newCount = post.getRatingCount() + 1;               // lectura del estado actual
    double newAvg = ((post.getAvgRating() * post.getRatingCount()) + stars) / newCount; // cálculo en memoria
    post.applyAggregates(newAvg, newCount);                  // escritura (vía dirty checking al hacer commit)

    authorMembership.addToScore(stars);
}
```

---

## 5. Métodos de acceso controlado entre módulos (`getXOrThrow`)

**Qué cambia respecto a fases anteriores.** Desde la Fase 3, un servicio ya podía llamar al método de **negocio** de otro módulo (`PostService` llamando a `MovieService.findOrCreateByTmdbId(...)`) sin que eso fuera un problema: es exactamente la colaboración entre módulos que la Sección 6 de la spec espera. Lo que esta fase introduce es distinto: un tipo de método de servicio cuyo único trabajo es **envolver una búsqueda por id con su propio `orElseThrow`**, pensado específicamente para que otros módulos puedan obtener una entidad sin tocar el `Repository` que la posee.

**Por qué se ha introducido ahora.** `RatingService` (módulo `ratings`) necesita, para ajustar el `total_score` del autor de un post, la fila de `GroupMember` correspondiente — una tabla que "pertenece" al módulo `groups`. Sin un método así, la alternativa sería inyectar `GroupMemberRepository` directamente en `RatingService`, saltándose la Sección 6 de la spec (*"ningún módulo accede directamente a las tablas de otro módulo"*). Esto ya había ocurrido sin corregir en la Fase 4 (`PostService` usaba `GroupRepository` directamente); esta fase lo arregla retroactivamente además de aplicarlo al código nuevo.

**Cómo funciona conceptualmente.** Son métodos deliberadamente "delgados" — no contienen ninguna regla de negocio nueva, solo centralizan el `findById(...).orElseThrow(...)` que, si no existiera este método, cada módulo que necesitara esa entidad tendría que repetir por su cuenta (y acoplarse al `Repository` ajeno al hacerlo). La diferencia con un método como `findOrCreateByTmdbId` es de propósito: aquél ejecuta una **acción de negocio** (busca o crea); estos solo **custodian el acceso de lectura** a una entidad que vive en otro módulo.

**Ejemplo aislado:**

```java
// Módulo "inventario": en vez de que "pedidos" inyecte ProductoRepository directamente...
@Service
public class ProductoService {
    public Producto getProductoOrThrow(Long id) {
        return productoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado: " + id));
    }
}
```

**Ejemplo en el proyecto**, los tres nuevos puntos de entrada:

```java
// GroupService.java — ya usado internamente por getById/rename/delete; ahora también público
public Group getGroupOrThrow(Long groupId) {
    return groupRepository.findById(groupId)
            .orElseThrow(() -> new ResourceNotFoundException("No existe ningún grupo con id " + groupId));
}
```

```java
// GroupMemberService.java
public GroupMember getActiveMembershipOrThrow(Long groupId, Long userId) {
    return groupMemberRepository.findByGroupIdAndUserIdAndStatus(groupId, userId, MemberStatus.ACTIVE)
            .orElseThrow(() -> new ResourceNotFoundException(
                    "El usuario " + userId + " no es miembro activo del grupo " + groupId));
}
```

```java
// PostService.java
public Post getPostEntityOrThrow(Long postId) {
    return postRepository.findById(postId)
            .orElseThrow(() -> new ResourceNotFoundException("No existe ningún post con id " + postId));
}
```

---

## 6. Persistencia compartida entre servicios dentro de la misma transacción

Esto **amplía** el concepto de *dirty checking* ya explicado en `FASE_2_TEORIA.md` (sección 3): allí, el servicio que cargaba la entidad con `findById(...)` era el mismo que luego la modificaba, dentro del mismo método. Aquí ocurre algo menos evidente a primera vista.

**Qué es lo nuevo.** `RatingService.rate()` está anotado con `@Transactional`. Dentro de ese método, llama a `postService.getPostEntityOrThrow(postId)` — un método de **otro** servicio — y luego muta directamente el objeto `Post` devuelto (`post.applyAggregates(...)`) **sin volver a llamar a ningún `save()`**. Esto funciona por dos motivos combinados:

1. **Propagación de transacciones de Spring**: cuando un método `@Transactional` (`rate`) llama a otro método, aunque ese método pertenezca a otra clase (`PostService.getPostEntityOrThrow`, que no lleva su propio `@Transactional`), por defecto **no se abre una transacción nueva** — la llamada se une a la transacción que ya estaba abierta (el modo de propagación por defecto es `REQUIRED`: "únete a la que haya, o crea una si no hay ninguna").
2. **Un único *persistence context* (EntityManager) por transacción**: todas las entidades cargadas durante esa misma transacción, sin importar desde qué clase se pidieron, están gestionadas por el mismo "cuaderno de seguimiento" de Hibernate. Por eso, cuando `RatingService` modifica el campo de un `Post` que en realidad cargó `PostService`, Hibernate lo sigue detectando como "sucio" y lo vuelca a la base de datos en el `COMMIT` final de `rate()`.

**Por qué es relevante entenderlo (y no solo que "funciona").** Si `getPostEntityOrThrow` estuviera anotado con su propia configuración de transacción distinta (por ejemplo, `@Transactional(propagation = Propagation.REQUIRES_NEW)`), el `Post` se cargaría y gestionaría en una transacción **separada**, que haría su propio commit al momento de volver — y entonces las mutaciones posteriores en `RatingService` no se guardarían donde uno esperaría, o se guardarían en un momento distinto al resto de cambios de `rate()`. Entender que la "frontera" real no es la clase de Java sino la transacción es lo que explica por qué este diseño (varios servicios colaborando sobre las mismas entidades) es seguro aquí.

**Ejemplo aislado:**

```java
@Service
class PedidoService {
    @Transactional
    Pedido getPedidoOrThrow(Long id) { return pedidoRepository.findById(id).orElseThrow(); }
}

@Service
class EnvioService {
    @Transactional // se une a una transaccion existente si ya hay una activa, o crea una nueva
    void marcarComoEnviado(Long pedidoId) {
        Pedido pedido = pedidoService.getPedidoOrThrow(pedidoId); // entidad gestionada por la MISMA transaccion
        pedido.marcarEnviado(); // sin pedidoRepository.save(): dirty checking lo guarda igualmente
    }
}
```

**Ejemplo en el proyecto** ([`RatingService.java`](src/main/java/com/sharebox/sharebox_api/modules/ratings/RatingService.java)):

```java
@Transactional
public Long rate(Long postId, RateRequest request, User rater) {
    Post post = postService.getPostEntityOrThrow(postId); // cargado por OTRO servicio...

    // ...varias comprobaciones...

    insertNewRating(post, authorMembership, rater, stars); // ...y mutado aqui, sin post.save()
    return groupId;
}
```

---

## Resumen de conceptos nuevos

1. `Short` como tipo Java para mapear una columna `SMALLINT`, y por qué conviene comprobar el mapeo arrancando el contexto antes de construir más código sobre él.
2. El patrón "upsert" resuelto en código de aplicación (comprobación previa + dos caminos INSERT/UPDATE) en vez de con SQL nativo, porque cada camino necesita ejecutar lógica de negocio adicional distinta.
3. La fórmula de la media incremental: mantener `avg_rating` actualizado a partir del valor anterior (usando `media × cantidad` como la suma implícita), con fórmulas distintas para insertar, editar y borrar, y una nota sobre precisión de punto flotante.
4. Condición de carrera en un patrón "leer, calcular en memoria, escribir" bajo aislamiento `READ_COMMITTED`: por qué `@Transactional` por sí solo no evita una actualización perdida bajo concurrencia real, y por qué se acepta como limitación conocida en esta fase.
5. Métodos de acceso controlado entre módulos (`getGroupOrThrow`, `getActiveMembershipOrThrow`, `getPostEntityOrThrow`): la diferencia entre un método de servicio que ejecuta una acción de negocio y uno que solo custodia el acceso de lectura a una entidad de otro módulo.
6. Persistencia compartida entre servicios dentro de la misma transacción: por qué el *dirty checking* sigue funcionando sobre una entidad cargada por un servicio distinto al que la modifica, gracias a la propagación de transacciones de Spring (`REQUIRED` por defecto) y a que ambos comparten el mismo *persistence context*.
