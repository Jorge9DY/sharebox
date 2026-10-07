# Fase 8 — Teoría: conceptos nuevos respecto a las Fases 1-7

Este documento recoge **solo** los conceptos de programación que aparecen por primera vez en la Fase 8 (manejo global de errores consolidado y tests de los servicios críticos), comparando el código de la Fase 8 (commit `0fbe683`) contra el de la Fase 7 (`4602711`) y las fases anteriores.

No se repiten aquí: `@RestControllerAdvice`/`@ExceptionHandler` como mecanismo básico y la jerarquía `ApiException` (desde la Fase 1), traducir una excepción de infraestructura a una de dominio (Fase 3, sección 6), Bean Validation, la autorización contextual que produce los 403 de grupo (Fase 2, sección 4), `thenAnswer` para devolver el argumento recibido (usado desde la Fase 2), `doThrow`/`never()`/`InOrder`, ni el experimento de control (Fase 7, sección 8), que aquí se reutiliza.

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. 401 frente a 403, y las cabeceras que exige un error HTTP

**Qué es.** Son dos códigos que se confunden a menudo:

- **401 Unauthorized** significa *"no sé quién eres"*: faltan credenciales o no son válidas. Pese al nombre, trata de **autenticación**.
- **403 Forbidden** significa *"sé quién eres y no puedes hacer esto"*. Trata de **autorización**.

Algunos códigos de error obligan a enviar una cabecera concreta (RFC 9110). Un 401 debe incluir `WWW-Authenticate`, que indica qué tipo de credencial espera el servidor; aquí, `Bearer`. Un 405 debe incluir `Allow` con los métodos que sí acepta la ruta.

**Para qué sirve.** Un cliente puede reaccionar distinto a cada caso. Ante un 401, lo normal es mandar al usuario al login. Ante un 403, enseñarle "no tienes permiso en este grupo".

**Por qué se ha usado en este proyecto.** Hasta la Fase 7, una petición sin token devolvía **403 vacío**, el mismo código que "no eres miembro del grupo". La spec no definía este caso, y elegiste 401. Ahora los dos casos se distinguen por el código y ambos llevan el formato JSON de la Sección 10.

**Cómo funciona conceptualmente.** En este proyecto, el 401 lo produce Spring Security antes de llegar a ningún controller (sección 6). Los 403 de grupo los siguen produciendo `NotGroupMemberException` e `InsufficientRoleException`, igual que desde la Fase 2.

**Ejemplo aislado:**

```http
GET /api/pedidos            (sin cabecera Authorization)
HTTP/1.1 401
WWW-Authenticate: Bearer

DELETE /api/health
HTTP/1.1 405
Allow: GET
```

**Ejemplo en el proyecto** (respuestas reales medidas en esta fase):

```
sin token       -> 401 {"status":401,"error":"UNAUTHORIZED","message":"Necesitas autenticarte: falta el token o no es válido.",...}
                   WWW-Authenticate: Bearer
PUT /api/health -> 405 {"status":405,"error":"METHOD_NOT_ALLOWED",...}
                   Allow: GET
```

---

## 2. Registrar errores con SLF4J, sin filtrar detalles al cliente

**Qué es.** SLF4J es la interfaz de *logging* que usa Spring Boot; por debajo escribe Logback. Cada clase obtiene un `Logger` con su nombre y emite mensajes con un **nivel**: `error`, `warn`, `info`, `debug` o `trace`. Los parámetros se marcan con `{}`, sin concatenar *strings*. Si el **último** argumento es una excepción y no tiene `{}` asociado, SLF4J imprime su traza completa.

**Para qué sirve.** Separar dos audiencias. El **cliente** recibe un mensaje genérico, sin detalles internos que puedan revelar cómo está construido el sistema. El **desarrollador** recibe en el log todo lo necesario para investigar.

**Por qué se ha usado en este proyecto.** En la versión de la Fase 7, las 8 peticiones que acababan en 500 dejaron **0 líneas** en el log: si ese 500 hubiera sido un bug real, no habría forma de encontrarlo. Ahora `handleUnexpected` registra método, ruta y traza. Solo se hace en el 500: los 4xx son errores del cliente, previstos, y registrarlos todos solo añadiría ruido.

**Cómo funciona conceptualmente.** `log.error("... {} {}", a, b, ex)` sustituye los dos `{}` por `a` y `b`. El tercer argumento sobra para los marcadores; como es una excepción, se imprime con su traza.

**Ejemplo aislado:**

```java
private static final Logger log = LoggerFactory.getLogger(PedidoService.class);

log.info("Pedido {} creado por {}", pedidoId, usuarioId);
log.error("Fallo al cobrar el pedido {}", pedidoId, ex);   // ex -> traza completa
```

**Ejemplo en el proyecto** ([`GlobalExceptionHandler.java`](src/main/java/com/sharebox/sharebox_api/shared/web/GlobalExceptionHandler.java)):

```java
@ExceptionHandler(Exception.class)
public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
    log.error("Error inesperado en {} {}", request.getMethod(), request.getRequestURI(), ex);
    return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Ha ocurrido un error inesperado.", request.getRequestURI());
}
```

El test `errorInesperado_responde500SinFiltrarDetallesInternos` comprueba que el mensaje de la excepción no llega al cliente.

---

## 3. `switch` con patrones de tipo, y el patrón sin nombre `_`

**Qué es.** Desde Java 21, un `switch` puede elegir rama según el **tipo** del valor, no solo según constantes. Además, cada caso puede declarar una variable ya convertida a ese tipo (`case MiExcepcion e ->`). Desde Java 22, si no vas a usar esa variable, puedes escribir `_` (patrón sin nombre) para decirlo explícitamente.

**Para qué sirve.** Sustituye las cadenas de `if (ex instanceof A a) ... else if (ex instanceof B b) ...` por una expresión que devuelve un valor. Con `->` no hay `break` ni riesgo de "caer" al caso siguiente.

**Por qué se ha usado en este proyecto.** Todas las excepciones del framework llegan al mismo método (sección 5). Hay que elegir un código y un mensaje según cuál sea, y para unas pocas se lee un dato de la excepción (`e.getParameterName()`, `e.getName()`...). Donde no se lee nada, se usa `_`: así el IDE deja de avisar de una variable sin usar.

**Cómo funciona conceptualmente.** Los casos se prueban **en orden** y gana el primero que encaja. Como `Exception` no es un tipo cerrado (`sealed`), el compilador no puede saber que se han cubierto todas las posibilidades y exige un `default`.

**Ejemplo aislado:**

```java
String describir(Object valor) {
    return switch (valor) {
        case Integer i when i < 0 -> "entero negativo";
        case Integer i -> "entero " + i;
        case String _ -> "un texto";         // no necesitamos la variable
        default -> "otra cosa";
    };
}
```

**Ejemplo en el proyecto** ([`GlobalExceptionHandler.java`](src/main/java/com/sharebox/sharebox_api/shared/web/GlobalExceptionHandler.java)):

```java
private String errorCodeFor(Exception ex, HttpStatus status) {
    return switch (ex) {
        case MethodArgumentNotValidException _ -> "VALIDATION_ERROR";
        case HttpMessageNotReadableException _ -> "MALFORMED_REQUEST";
        case MissingServletRequestParameterException _ -> "MISSING_PARAMETER";
        case MethodArgumentTypeMismatchException _ -> "INVALID_PARAMETER";
        default -> status.name(); // METHOD_NOT_ALLOWED, UNSUPPORTED_MEDIA_TYPE, NOT_FOUND...
    };
}
```

---

## 4. Cómo elige Spring qué `@ExceptionHandler` usar

**Qué es.** Si varios `@ExceptionHandler` podrían atender una excepción, Spring elige el que declara el tipo **más cercano** en la jerarquía de herencia. Un manejador de `Exception` solo actúa cuando no hay ninguno más específico.

**Para qué sirve.** Permite tener un "atrapa-todo" (`Exception` → 500) sin que se coma los casos concretos.

**Por qué es relevante en este proyecto.** Explica el bug que había hasta la Fase 7. Ningún manejador declaraba `HttpMessageNotReadableException` (JSON malformado) ni el resto de excepciones del framework, así que el más cercano era el de `Exception` y todas acababan en 500. Explica también un detalle del cambio: la clase base que heredamos (sección 5) ya declara su propio manejador para `MethodArgumentNotValidException`. Dos manejadores para **exactamente** el mismo tipo son ambiguos, y según la documentación de Spring la aplicación no arranca. Por eso nuestro manejo de la validación pasó de un `@ExceptionHandler` propio a la lógica común de la sección 5. No llegamos a provocar ese error de arranque; lo evitamos de antemano.

**Cómo funciona conceptualmente.** Para cada manejador, Spring mide cuántos "saltos" de herencia hay entre la excepción lanzada y el tipo declarado, y gana la distancia menor. Un manejador que declara `HttpMessageNotReadableException` está a distancia cero de esa excepción; el de `Exception` está a varios saltos. Por eso gana el específico, si existe.

**Ejemplo aislado:**

```java
@ExceptionHandler(IllegalArgumentException.class)   // gana para IllegalArgumentException
ResponseEntity<?> malArgumento(...) { ... }

@ExceptionHandler(RuntimeException.class)           // gana para otras RuntimeException
ResponseEntity<?> runtime(...) { ... }

@ExceptionHandler(Exception.class)                  // solo para lo que no encaje arriba
ResponseEntity<?> resto(...) { ... }
```

**Ejemplo en el proyecto:** `ApiException` (y sus subclases, como `LastAdminException`), `DataIntegrityViolationException`, la lista de excepciones del framework que declara la clase base, y finalmente `Exception` como último recurso.

---

## 5. Extender una clase base del framework: un único punto de traducción

**Qué es.** Algunas clases de Spring están pensadas para heredarse: ya implementan el comportamiento habitual y dejan métodos `protected` para que sustituyas solo una parte. `ResponseEntityExceptionHandler` declara un `@ExceptionHandler` para unas veinte excepciones del propio Spring MVC, y ya sabe qué código HTTP corresponde a cada una: 400, 405, 415, 404... Cada caso pasa por un método final común, `handleExceptionInternal`, que construye la respuesta.

**Para qué sirve.** Para sustituir **un solo método** en vez de escribir veinte manejadores, incluidos los de excepciones en las que no habríamos pensado.

**Por qué se ha usado en este proyecto.** Lo elegiste frente a escribir un `@ExceptionHandler` explícito por excepción: menos código y cobertura de casos que no habíamos previsto, a cambio de tener que entender qué hace la clase base. Sobrescribimos `handleExceptionInternal` para cambiar solo el **cuerpo**: en lugar del formato de Spring (`ProblemDetail`), el nuestro (`ErrorResponse`).

**Cómo funciona conceptualmente.** Nuestro método construye el `ErrorResponse` y luego llama a `super.handleExceptionInternal(...)` pasándole ese cuerpo. Así se conserva el resto del trabajo de la clase base, como las cabeceras que ya ha preparado: la `Allow` del 405 que medimos viene de ahí, no de nuestro código. Es el patrón de "método plantilla": la clase base fija los pasos y la subclase personaliza uno.

**Ejemplo aislado:**

```java
public abstract class Informe {
    public final String generar() {                 // pasos fijos
        return cabecera() + cuerpo() + pie();
    }
    protected String cabecera() { return "INFORME\n"; }
    protected abstract String cuerpo();              // la subclase decide
    protected String pie() { return "\n-- fin --"; }
}
```

**Ejemplo en el proyecto** ([`GlobalExceptionHandler.java`](src/main/java/com/sharebox/sharebox_api/shared/web/GlobalExceptionHandler.java)):

```java
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        ErrorResponse errorBody = new ErrorResponse(Instant.now(), status.value(), errorCodeFor(ex, status),
                messageFor(ex, status), ((ServletWebRequest) request).getRequest().getRequestURI());
        return super.handleExceptionInternal(ex, errorBody, headers, statusCode, request);
    }
}
```

---

## 6. Dónde ocurre cada error: cadena de filtros frente a controller

**Qué es.** Una petición atraviesa dos zonas. Primero, la **cadena de filtros** del servidor de servlets, donde vive Spring Security (incluido nuestro `JwtAuthFilter`, desde la Fase 1). Después, el `DispatcherServlet` de Spring MVC, que elige el controller y lo ejecuta. Un `@RestControllerAdvice` **solo ve las excepciones de la segunda zona**. Lo que se decide en los filtros nunca le llega.

**Para qué sirve saberlo.** Para buscar en el sitio correcto cuando una respuesta no tiene el formato esperado.

**Por qué se ha usado en este proyecto.** La respuesta a una petición sin token es exactamente ese caso. `JwtAuthFilter` no autentica la petición, y Spring Security la rechaza en la cadena de filtros porque la ruta exige estar autenticado. Por defecto llama a un `AuthenticationEntryPoint` que responde 403 sin cuerpo, y por eso ningún cambio en el `GlobalExceptionHandler` podía arreglarlo. La solución es dar a Spring Security **nuestro propio** entry point, que escribe el JSON directamente en la respuesta.

**Cómo funciona conceptualmente.** `AuthenticationEntryPoint` es una interfaz con un único método, `commence(request, response, excepción)`. Spring Security lo llama cuando una ruta protegida recibe una petición anónima. No hay `ResponseEntity` ni conversión automática a JSON: se escribe a mano el estado, las cabeceras y el cuerpo (serializado con el mismo `JsonMapper` de Jackson que usa el resto de la API).

**Ejemplo aislado:**

```java
http.exceptionHandling(e -> e.authenticationEntryPoint((request, response, ex) -> {
    response.setStatus(401);
    response.setContentType("application/json");
    response.getWriter().write("{\"error\":\"UNAUTHORIZED\"}");
}));
```

**Ejemplo en el proyecto** ([`JsonAuthenticationEntryPoint.java`](src/main/java/com/sharebox/sharebox_api/shared/security/JsonAuthenticationEntryPoint.java) y [`SecurityConfig.java`](src/main/java/com/sharebox/sharebox_api/shared/security/SecurityConfig.java)):

```java
@Override
public void commence(HttpServletRequest request, HttpServletResponse response,
                     AuthenticationException authException) throws IOException {
    ErrorResponse body = new ErrorResponse(Instant.now(), HttpStatus.UNAUTHORIZED.value(), "UNAUTHORIZED",
            "Necesitas autenticarte: falta el token o no es válido.", request.getRequestURI());

    response.setStatus(HttpStatus.UNAUTHORIZED.value());
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    jsonMapper.writeValue(response.getOutputStream(), body);
}
```

```java
// SecurityConfig
.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(authenticationEntryPoint))
```

---

## 7. Probar la capa web sin arrancar la aplicación: MockMvc *standalone*

**Qué es.** MockMvc simula peticiones HTTP contra Spring MVC sin servidor real ni red. En modo *standalone* (`MockMvcBuilders.standaloneSetup(...)`) ni siquiera arranca el contexto de Spring: monta solo los controllers y el `@ControllerAdvice` que le pases. Las respuestas se comprueban con `jsonPath("$.campo")` y con *matchers* de Hamcrest (`containsString`, `not`...). Para probar una clase que trabaja directamente con la petición y la respuesta de servlets, Spring ofrece `MockHttpServletRequest` y `MockHttpServletResponse`.

**Para qué sirve.** Para probar el **contrato HTTP** (código, cuerpo JSON y cabeceras) en milisegundos, sin base de datos ni seguridad.

**Por qué se ha usado en este proyecto.** El contrato de errores no depende de ningún controller real, así que el test define un controller mínimo con un endpoint por caso (cuerpo con enum, `@PathVariable Long`, `@RequestParam` obligatorio, una excepción de dominio y un bug). Así se prueba el `GlobalExceptionHandler` real, aislado. El entry point se prueba con `MockHttpServletRequest`/`MockHttpServletResponse`: se le llama directamente y se lee lo que ha escrito.

**Qué NO prueba.** Como no hay contexto ni Spring Security, estos tests no demuestran que el entry point esté **conectado**: eso lo confirman `contextLoads` (que arranca la aplicación completa) y la batería en vivo (sección 9).

**Ejemplo aislado:**

```java
MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new SaludoController()).build();

mockMvc.perform(get("/saludo").param("nombre", "Ana"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.texto").value("Hola, Ana"));
```

**Ejemplo en el proyecto** ([`GlobalExceptionHandlerTest.java`](src/test/java/com/sharebox/sharebox_api/shared/web/GlobalExceptionHandlerTest.java)):

```java
private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
        .setControllerAdvice(new GlobalExceptionHandler())
        .build();

@Test
void metodoNoPermitido_responde405ConservandoLaCabeceraAllow() throws Exception {
    mockMvc.perform(delete("/test/search"))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(jsonPath("$.error").value("METHOD_NOT_ALLOWED"))
            .andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")));
}
```

---

## 8. Un *fake* en memoria con `doAnswer`, y comprobar un cálculo incremental contra el cálculo desde cero

**Qué es.** Un *stub* normal de Mockito devuelve siempre lo mismo. Con `thenAnswer`/`doAnswer`, el mock ejecuta **código** en cada llamada, y ese código puede leer y modificar un estado compartido, por ejemplo un `Map`. Así un mock de repositorio se comporta como una pequeña "base de datos" en memoria: `save` guarda en el mapa, `find` busca en él y `delete` borra. A eso se le llama un *fake*.

Junto con eso, una técnica de test: aplicar una **secuencia** de operaciones y comparar el resultado mantenido de forma incremental con el mismo valor **recalculado desde cero**.

**Para qué sirve.** Los tests de la Fase 5 comprobaban cada fórmula por separado, con un estado inicial inventado. Una secuencia comprueba además que las fórmulas **encajan entre sí**: que lo que deja una inserción es un buen punto de partida para la siguiente edición o borrado.

**Por qué se ha usado en este proyecto.** El criterio de "hecho" de la Fase 8 pide tests que cubran el cálculo incremental. El test inserta tres puntuaciones, edita una y borra otra. Luego calcula desde cero (contando y sumando lo que queda en el mapa) el `rating_count`, la media y el `total_score`, y exige que coincidan con los incrementales. La media se compara con un margen (`within(1e-9)`) porque las operaciones con `double` acumulan pequeños errores de redondeo. Como control, introduje un error en la fórmula del score de una edición y el test falló, igual que el test de edición que ya existía.

**Ejemplo aislado:**

```java
Map<Long, Producto> almacen = new HashMap<>();
when(repo.save(any(Producto.class))).thenAnswer(inv -> {
    Producto p = inv.getArgument(0);
    almacen.put(p.getId(), p);
    return p;
});
when(repo.findById(any())).thenAnswer(inv -> Optional.ofNullable(almacen.get(inv.<Long>getArgument(0))));
```

**Ejemplo en el proyecto** ([`RatingServiceTest.java`](src/test/java/com/sharebox/sharebox_api/modules/ratings/RatingServiceTest.java)):

```java
ratingService.rate(50L, new RateRequest(5), ana);   // insert
ratingService.rate(50L, new RateRequest(2), beto);  // insert
ratingService.rate(50L, new RateRequest(4), cris);  // insert
ratingService.rate(50L, new RateRequest(3), ana);   // update: 5 -> 3
ratingService.deleteRating(50L, beto);              // delete del 2

List<Short> remaining = stored.values().stream().map(Rating::getStars).toList();
int expectedCount = remaining.size();
int expectedSum = remaining.stream().mapToInt(Short::intValue).sum();
assertThat(post.getRatingCount()).isEqualTo(expectedCount);
assertThat(post.getAvgRating()).isCloseTo((double) expectedSum / expectedCount, within(1e-9));
assertThat(authorMembership.getTotalScore()).isEqualTo(expectedSum);
```

---

## 9. Medir el "antes" con `git worktree` (y aislar un cambio con `git stash`)

**Qué es.** `git worktree add <carpeta> <rama>` crea una **segunda copia de trabajo** del mismo repositorio, con otra rama o commit, en otra carpeta. Comparte el historial y no toca tu copia principal. `git stash push -- <archivo>` aparta temporalmente los cambios de un archivo, y `git stash pop` los recupera.

**Para qué sirve.** Para comparar dos versiones del código ejecutándolas de verdad, sin cambiar de rama ni arriesgar tu trabajo en curso.

**Por qué se ha usado en este proyecto.** Docker estaba parado cuando escribí el código. Para tener igualmente una comparación honesta, arranqué después `Post-fase-7` en un *worktree* temporal, pasé la batería de 17 peticiones, lo paré y pasé la misma batería contra `Post-fase-8`. Al terminar eliminé el *worktree*. Para el experimento de control del handler usé `git stash` sobre ese único archivo y comprobé después que el contenido restaurado era idéntico.

**Cómo funciona conceptualmente.** Cada *worktree* tiene su propio directorio, su propio `HEAD` y su propio índice, pero un único almacén de objetos `.git`. No se puede tener la misma rama abierta en dos *worktrees* a la vez; por eso el temporal se creó con `--detach` sobre el commit de `Post-fase-7`.

**Ejemplo aislado:**

```bash
git worktree add --detach ../app-antes v1.0   # copia de la versión anterior
cd ../app-antes && ./ejecutar-pruebas.sh       # medir
cd - && git worktree remove ../app-antes       # limpiar
```

**Ejemplo en el proyecto** (resultado de la batería, resumido):

| Caso | `Post-fase-7` | `Post-fase-8` |
|---|---|---|
| JSON malformado, cuerpo vacío, enum inválido | 500 | 400 `MALFORMED_REQUEST` |
| `/api/groups/abc` | 500 | 400 `INVALID_PARAMETER` |
| Búsqueda sin `?q=` | 500 | 400 `MISSING_PARAMETER` |
| `PUT /api/health` | 500 | 405 + `Allow: GET` |
| `Content-Type: text/plain` | 500 | 415 |
| Ruta inexistente | 500 | 404 |
| Sin token / token inválido | 403 sin cuerpo | 401 JSON + `WWW-Authenticate: Bearer` |
| Las 7 excepciones de la Sección 10 | correctas | sin cambios |

---

## Resumen de conceptos nuevos

1. 401 (no sé quién eres) frente a 403 (no puedes), y las cabeceras que exigen algunos errores HTTP (`WWW-Authenticate` en un 401, `Allow` en un 405).
2. *Logging* con SLF4J: niveles, parámetros `{}`, la excepción como último argumento, y separar lo que ve el cliente (mensaje genérico) de lo que ve el desarrollador (traza en el log).
3. `switch` con patrones de tipo (Java 21) y el patrón sin nombre `_` (Java 22).
4. Cómo elige Spring qué `@ExceptionHandler` atiende una excepción (el tipo más cercano en la herencia), por qué eso producía los 500, y la ambigüedad de dos manejadores para el mismo tipo.
5. Extender una clase base del framework (`ResponseEntityExceptionHandler`) y sustituir un único método "embudo", llamando a `super` para conservar el resto de su comportamiento.
6. Cadena de filtros frente a controller: por qué el `@RestControllerAdvice` no ve los errores de autenticación, y el `AuthenticationEntryPoint` como su punto de respuesta.
7. MockMvc *standalone*, `jsonPath` y Hamcrest para probar el contrato HTTP sin contexto, `MockHttpServletRequest`/`Response` para probar un componente de servlets, y los límites de estas pruebas.
8. Un *fake* en memoria con `thenAnswer`/`doAnswer` y un test de secuencia que compara el cálculo incremental con el cálculo desde cero.
9. `git worktree` para ejecutar y medir la versión anterior en paralelo, y `git stash` para aislar un cambio durante un experimento de control.
