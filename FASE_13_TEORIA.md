# Fase 13 — Teoría: documentación de la API con OpenAPI y Swagger UI

Este documento recoge los conceptos que aparecen por primera vez en la Fase 13 (documentación de la API), comparando el código de la Fase 13 (commit `64c8057`) contra el de la Fase 12 (`c908629`).

No se repiten aquí: el BOM de Spring Boot y las versiones gestionadas (Fase 10), `permitAll` en la cadena de seguridad (Fases 1 y 9), el formato de error `ErrorResponse` (Sección 10, Fases 1 y 8), los códigos 401/403/429 (Fases 8 y 12), los tests de integración sobre el contexto completo (Fase 10) ni el experimento de control.

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. OpenAPI (la especificación) y Swagger UI (la herramienta)

**Qué es.** Dos cosas que a menudo se confunden:
- **OpenAPI** es un **formato estándar** (un documento JSON o YAML) que describe una API HTTP de forma que lo entienden tanto personas como programas. Recoge qué rutas existen, qué parámetros y cuerpos aceptan, qué devuelven en cada caso y cómo se autentican.
- **Swagger UI** es una **página web** que lee ese documento y lo muestra de forma navegable, con un botón *"Try it out"* para hacer peticiones reales desde el navegador.

**Para qué sirve.**
- **Quien no ha escrito la API**, como el futuro frontend o un reclutador que mira el portfolio, puede entenderla y probarla sin leer el código.
- **Al ser un estándar**, otras herramientas pueden generar a partir de él clientes en otros lenguajes, *mocks* o tests.

**Por qué se ha usado en este proyecto.** Es uno de los criterios de "acabado" del plan: *"API documentada con OpenAPI/Swagger UI y lista para un frontend"*. En la demo online, Swagger UI será la **puerta de entrada**. Un visitante podrá registrarse, pulsar *Authorize* y probar el ranking sin instalar nada.

**Cómo funciona conceptualmente.** La aplicación sirve dos rutas:
- **`/v3/api-docs`**: el documento OpenAPI en JSON (unos 20 KB en nuestro caso).
- **`/swagger-ui.html`**: redirige a `/swagger-ui/index.html`, la página que descarga ese JSON y lo pinta.

**Ejemplo aislado** (fragmento mínimo de un documento OpenAPI):

```json
{
  "openapi": "3.1.0",
  "info": { "title": "Tienda API", "version": "1.0.0" },
  "paths": {
    "/productos/{id}": {
      "get": {
        "parameters": [{ "name": "id", "in": "path", "required": true, "schema": { "type": "integer" } }],
        "responses": { "200": { "description": "OK" }, "404": { "description": "No existe" } }
      }
    }
  }
}
```

**Ejemplo en el proyecto:** con la app arrancada, **http://localhost:8080/swagger-ui.html**.

---

## 2. Documentación generada desde el código (*code-first*) con springdoc

**Qué es.** Hay dos maneras de llegar a un documento OpenAPI:
- **API-first:** se escribe primero el documento y después el código que lo cumple.
- **Code-first:** se escribe el código y una herramienta **genera** el documento leyendo los controllers.

**springdoc-openapi** es la herramienta *code-first* de referencia en Spring. Al arrancar, recorre los `@RestController` y deduce rutas, métodos HTTP, parámetros, cuerpos (los `record` de request) y tipos de respuesta.

**Para qué sirve.** La documentación **no se desincroniza** del código: si cambias un DTO, el documento cambia solo. En API-first hay que mantener las dos cosas a la par.

**Por qué se ha usado en este proyecto.** Los 21 endpoints ya existían y funcionaban. Escribir a mano un documento de cientos de líneas habría duplicado información que ya está en el código. Antes de configurar nada, se arrancó la app y se miró qué generaba springdoc **por sí solo**:
- **Ya funcionaba bastante:** 12 KB de especificación, todas las rutas y los DTOs.
- **Ocultaba bien los parámetros que el cliente no envía:** el usuario autenticado (`@AuthenticationPrincipal User currentUser`) y la `HttpServletRequest` del login.
- **Tenía defectos:**
  - el título genérico "OpenAPI definition";
  - etiquetas con nombres de clase (`post-controller`);
  - ningún esquema de seguridad;
  - `pageable` mal descrito (sección 8).

**Cómo funciona conceptualmente.** Lo que springdoc **puede deducir** del código (tipos, rutas, validaciones como `@NotBlank`), lo deduce. Lo que **no puede** saber (para qué sirve un endpoint, qué errores de negocio devuelve, cómo se autentica la API), hay que contárselo con anotaciones y configuración. Ese es el trabajo de esta fase.

**Ejemplo aislado:**

```java
@GetMapping("/productos/{id}")
public ProductoDto get(@PathVariable Long id) { ... }
// springdoc deduce: GET /productos/{id}, parámetro "id" entero obligatorio, respuesta 200 con el esquema ProductoDto
```

**Ejemplo en el proyecto:** la única dependencia nueva en [`pom.xml`](pom.xml), `springdoc-openapi-starter-webmvc-ui`, que incluye el generador y Swagger UI.

---

## 3. Una dependencia fuera del BOM: elegir la versión y verificar la compatibilidad

**Qué es.** En la Fase 10, Testcontainers venía en el BOM de Spring Boot, y su versión la decidía Spring. springdoc **no** está en ese BOM, así que la versión la tiene que elegir el proyecto, y con ella la responsabilidad de que sea compatible.

**Para qué sirve hacerlo bien.** Una librería compilada contra otra versión mayor de Spring puede fallar en tiempo de ejecución con errores muy confusos (clases o métodos que no existen). Spring Boot 4 cambió bastantes paquetes respecto al 3.

**Por qué se ha hecho así en este proyecto.** La comprobación tuvo tres pasos:
1. **¿Está en el BOM?** `grep springdoc` sobre `spring-boot-dependencies-4.1.1.pom` dio 0 resultados.
2. **¿Qué versiones existen?** El índice de Maven Central (`maven-metadata.xml`) mostró la rama 3.x como la última, en concreto la **3.1.1**, publicada el 6 de septiembre de 2026.
3. **¿Contra qué Spring Boot está compilada?** El `pom` padre de `springdoc-openapi 3.1.1` hereda de **`spring-boot-starter-parent` 4.1.0**. Nosotros usamos la 4.1.1, una versión de parche posterior: compatible.

Después, `dependency:tree -Dverbose` confirmó que springdoc no arrastraba versiones de Spring en conflicto con las que fija el BOM.

**Cómo funciona conceptualmente.** La versión se declara en una **propiedad** del `pom.xml`. Así se ve de un vistazo que es una decisión del proyecto, y actualizarla es tocar una sola línea. Un comentario deja constancia de por qué esa versión.

**Ejemplo aislado:**

```xml
<properties>
    <libreria.version>2.4.0</libreria.version>
</properties>
...
<dependency>
    <groupId>com.ejemplo</groupId>
    <artifactId>libreria</artifactId>
    <version>${libreria.version}</version>
</dependency>
```

**Ejemplo en el proyecto** ([`pom.xml`](pom.xml)):

```xml
<!-- springdoc no está en el BOM de Spring Boot: la 3.1.1 está compilada contra Spring Boot 4.1.0 -->
<springdoc.version>3.1.1</springdoc.version>
```

---

## 4. Anotaciones de documentación: `@Tag`, `@Operation`, `@ApiResponse` y `@Parameter`

**Qué es.** Las anotaciones de `io.swagger.v3.oas.annotations` añaden al documento lo que el código no expresa:

| Anotación | Dónde | Qué aporta |
|---|---|---|
| `@Tag` | Clase del controller | Agrupa sus endpoints bajo un nombre legible ("Groups" en vez de `group-controller`) |
| `@Operation` | Método | Resumen y descripción del endpoint |
| `@ApiResponse` | Método | Una respuesta posible: su código y su descripción o referencia |
| `@Parameter` | Parámetro | Descripción y ejemplo de un parámetro |

**Para qué sirve.** Para documentar las **reglas de negocio**: qué hace `LAST_ADMIN`, que puntuar de nuevo sustituye la nota anterior, que expulsar es un *soft delete*, que el login devuelve 429 incluso con la contraseña correcta...

**Por qué se ha usado en este proyecto.** Los textos están en **inglés**, según tu decisión para la documentación pública del portfolio. Los mensajes de error de la API siguen en español, y la descripción general lo avisa. Hay una regla importante: las anotaciones **no cambian el comportamiento**. Antes del commit se filtró el diff de los controllers quitando las líneas de anotaciones e imports, y solo quedaron parámetros que habían recibido una anotación: ninguna línea de lógica cambió.

**Un requisito legal incluido.** Las condiciones de uso de la API de TMDB exigen atribución. La descripción general incluye el aviso *"This product uses the TMDB API but is not endorsed or certified by TMDB"*. Volverá a aparecer en el README (Fase 16).

**Cómo funciona conceptualmente.** springdoc combina lo que deduce del código con lo que dicen las anotaciones. Cuando las dos fuentes hablan de lo mismo, mandan las anotaciones, y eso tiene consecuencias (sección 9).

**Ejemplo aislado:**

```java
@Tag(name = "Orders")
@RestController
class OrderController {
    @Operation(summary = "Cancel an order", description = "Only orders not yet shipped.")
    @ApiResponse(responseCode = "409", description = "Already shipped")
    @PostMapping("/orders/{id}/cancel")
    OrderDto cancel(@Parameter(description = "Order id") @PathVariable Long id) { ... }
}
```

**Ejemplo en el proyecto** ([`GroupController.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupController.java)):

```java
@Operation(summary = "Change a member's role",
        description = "Admins only. Demoting the last active admin is rejected with 409 LAST_ADMIN.")
@ApiResponse(responseCode = "200", description = "OK")
@ApiResponse(responseCode = "403", ref = "Forbidden")
@ApiResponse(responseCode = "404", ref = "NotFound")
@ApiResponse(responseCode = "409", ref = "Conflict")
@PatchMapping("/{id}/members/{userId}")
public GroupMemberDto updateMemberRole(...) { ... }
```

---

## 5. Componentes reutilizables y `$ref`: no repetir lo mismo en 21 endpoints

**Qué es.** Un documento OpenAPI tiene una sección `components` donde se definen piezas **una sola vez**: esquemas de datos, respuestas, esquemas de seguridad... En cualquier otro punto se usan mediante una **referencia**: `{"$ref": "#/components/responses/NotFound"}`. El `#/...` es una ruta dentro del propio documento.

**Para qué sirve.** Es el principio *DRY* (*Don't Repeat Yourself*) aplicado a la documentación. Si mañana cambia la descripción de un 404, se cambia en un sitio y no en doce.

**Por qué se ha usado en este proyecto.** Todos los errores comparten el mismo cuerpo, `ErrorResponse`. Sin componentes, cada `@ApiResponse` de error tendría que repetir el esquema completo. En su lugar:
- `OpenApiConfig` define **7 respuestas reutilizables**: `BadRequest`, `Unauthorized`, `Forbidden`, `NotFound`, `Conflict`, `TooManyRequests` e `InternalError`, todas con el esquema `ErrorResponse`.
- Los controllers solo las referencian: `@ApiResponse(responseCode = "404", ref = "NotFound")`.

**Un detalle.** Ningún controller **devuelve** un `ErrorResponse`: solo aparece cuando algo falla, y lo produce el `GlobalExceptionHandler`. Por eso springdoc no lo habría descubierto solo. Se registra explícitamente con `ModelConverters.getInstance().read(ErrorResponse.class)`, que convierte la clase Java en su esquema.

**Cómo funciona conceptualmente.** Una referencia rota (que apunta a algo que no existe) hace que Swagger UI muestre errores o respuestas vacías. Por eso se auditó que los `$ref` resuelven (sección 9) y se dejó un test que lo comprueba (sección 10).

**Ejemplo aislado:**

```json
"components": {
  "responses": {
    "NotFound": { "description": "No existe", "content": { "application/json": { "schema": { "$ref": "#/components/schemas/Error" } } } }
  }
},
"paths": { "/productos/{id}": { "get": { "responses": { "404": { "$ref": "#/components/responses/NotFound" } } } } }
```

**Ejemplo en el proyecto** ([`OpenApiConfig.java`](src/main/java/com/sharebox/sharebox_api/shared/web/OpenApiConfig.java)):

```java
.addResponses("NotFound", error("The requested resource does not exist."))
...
ModelConverters.getInstance().read(ErrorResponse.class).forEach(components::addSchemas);

private static ApiResponse error(String description) {
    Schema<?> errorSchema = new Schema<>().$ref("#/components/schemas/ErrorResponse");
    return new ApiResponse().description(description)
            .content(new Content().addMediaType("application/json", new MediaType().schema(errorSchema)));
}
```

---

## 6. La seguridad dentro de la documentación: esquema Bearer, requisito global y excepciones públicas

**Qué es.** OpenAPI puede describir cómo se autentica la API:
- **`securitySchemes`** define **qué** mecanismos existen. Aquí, HTTP Bearer con formato JWT.
- **`security`** dice **dónde** se exigen. Puede ponerse a nivel global (todo el documento) o en cada operación. Una lista **vacía** (`security: []`) en una operación significa "esta no requiere nada" y anula el requisito global.

**Para qué sirve.** Con el esquema definido, Swagger UI muestra el botón **Authorize**. Pegas el token una vez y lo envía en la cabecera `Authorization: Bearer ...` de todas las peticiones protegidas. Además, marca con un candado los endpoints que lo necesitan.

**Por qué se ha usado en este proyecto.** La regla real de la API es "todo requiere JWT salvo `/api/auth/**` y `/api/health`". En la documentación se refleja igual:
- **Un requisito global** de `bearerAuth`.
- **Las rutas públicas lo anulan** con una lista vacía, aplicada por el personalizador de la sección 7.

La propia descripción explica el flujo: registrarse o hacer login, copiar el token, pulsar *Authorize* y pegarlo.

**Documentación pública frente a seguridad.** Las rutas `/v3/api-docs/**`, `/swagger-ui/**` y `/swagger-ui.html` se añadieron a `permitAll`. Documentar la API **no** debilita su seguridad, porque los endpoints siguen exigiendo token (verificado: `/api/users/me` sin token sigue respondiendo 401). Lo que sí hace es facilitar que alguien conozca la superficie de la API. En una API interna de empresa a veces se desactiva en producción. Aquí es justo lo que se busca: es un portfolio con demo pública.

**Ejemplo aislado:**

```json
"components": { "securitySchemes": { "bearerAuth": { "type": "http", "scheme": "bearer", "bearerFormat": "JWT" } } },
"security": [ { "bearerAuth": [] } ],
"paths": { "/login": { "post": { "security": [] } } }
```

**Ejemplo en el proyecto** ([`OpenApiConfig.java`](src/main/java/com/sharebox/sharebox_api/shared/web/OpenApiConfig.java) y [`SecurityConfig.java`](src/main/java/com/sharebox/sharebox_api/shared/security/SecurityConfig.java)):

```java
.addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
        .description("JWT returned by /api/auth/register or /api/auth/login (valid for 60 minutes)."))
...
.addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH)); // por defecto, todo requiere JWT
```

```java
.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
```

---

## 7. Transformar el documento generado con un `OpenApiCustomizer`

**Qué es.** Un `OpenApiCustomizer` es un bean que springdoc llama **después** de generar el documento, pasándole el objeto `OpenAPI` completo para que lo modifiques con código. Es un paso de **post-procesado** sobre el resultado de la generación automática.

**Para qué sirve.** Para reglas que se aplican a **muchas operaciones a la vez** y que sería repetitivo y propenso a olvidos poner con anotaciones en cada método.

**Por qué se ha usado en este proyecto.** Hay errores que comparten todos o casi todos los endpoints. El personalizador recorre todas las operaciones y aplica cuatro reglas:

| Regla | Condición |
|---|---|
| Quitar el candado (`security: []`) | La ruta empieza por `/api/auth/` o `/api/health` |
| Añadir **401** `Unauthorized` | Cualquier operación protegida |
| Añadir **400** `BadRequest` | La operación recibe un cuerpo o parámetros (un id con formato erróneo también da 400 desde la Fase 8) |
| Añadir **500** `InternalError` | Todas |

Usa `putIfAbsent`: si un controller ya declaró ese código con una descripción propia (como el 401 del login, "contraseña incorrecta"), **no lo pisa**.

**Cómo funciona conceptualmente.** Lo **común** se resuelve con código, en un solo sitio; lo **específico** de cada endpoint (403, 404, 409, 429), con anotaciones en el propio método. Es el mismo reparto que en la seguridad del proyecto: una regla general en `SecurityConfig` y la autorización concreta en cada servicio.

**Ejemplo aislado:**

```java
@Bean
OpenApiCustomizer addRateLimitHeaderDocs() {
    return openApi -> openApi.getPaths().values().forEach(path ->
            path.readOperations().forEach(op -> op.addExtension("x-rate-limited", true)));
}
```

**Ejemplo en el proyecto** ([`OpenApiConfig.java`](src/main/java/com/sharebox/sharebox_api/shared/web/OpenApiConfig.java)):

```java
@Bean
OpenApiCustomizer commonResponsesCustomizer() {
    return openApi -> openApi.getPaths().forEach((path, pathItem) -> pathItem.readOperations().forEach(operation -> {
        boolean isPublic = PUBLIC_PATH_PREFIXES.stream().anyMatch(path::startsWith);
        if (isPublic) {
            operation.setSecurity(List.of()); // anula el requisito global de JWT
        } else {
            operation.getResponses().putIfAbsent("401", ref("Unauthorized"));
        }
        ...
        operation.getResponses().putIfAbsent("500", ref("InternalError"));
    }));
}
```

---

## 8. `@ParameterObject`: cuando la documentación revela un malentendido

**Qué es.** `@ParameterObject` le indica a springdoc que un parámetro que es un **objeto** (`Pageable`) en realidad se envía como **varios parámetros sueltos** en la URL, y que debe documentar cada campo por separado.

**Para qué sirve.** Spring construye el `Pageable` a partir de `?page=0&size=20&sort=createdAt,desc`. Pero springdoc, sin la anotación, ve un objeto y lo describe como un único parámetro.

**Por qué se ha usado en este proyecto.** La primera generación describía un parámetro `pageable`, **obligatorio**, de tipo objeto, en los 4 endpoints paginados (grupos, miembros, posts y ranking). Es falso en dos sentidos:
- no existe un parámetro llamado `pageable`;
- la paginación es opcional, porque `@PageableDefault(size = 20)` pone valores por defecto.

Un desarrollador de frontend que confiara en esa documentación habría enviado `?pageable=...` y no habría funcionado. Con `@ParameterObject`, aparecen `page`, `size` y `sort` como **opcionales**.

**Cómo funciona conceptualmente.** La documentación generada es un **espejo** de cómo la herramienta entiende el código, y no siempre coincide con cómo funciona en realidad. Por eso hay que **leerla**, no solo generarla.

**Ejemplo aislado:**

```java
@GetMapping("/productos")
Page<ProductoDto> list(@ParameterObject Pageable pageable) { ... }
// documentado como: page (opcional), size (opcional), sort (opcional)
```

**Ejemplo en el proyecto** ([`RankingController.java`](src/main/java/com/sharebox/sharebox_api/modules/ranking/RankingController.java)):

```java
public PageResponse<RankingEntryDto> getRanking(@PathVariable Long groupId,
                                                  @AuthenticationPrincipal User currentUser,
                                                  @ParameterObject @PageableDefault(size = 20) Pageable pageable)
```

---

## 9. Auditar la especificación generada (y el 200 que desaparecía)

**Qué es.** "Generada automáticamente" no significa "correcta". **Auditar** la especificación consiste en leerla con un programa y comprobar propiedades que deben cumplirse en todas las operaciones.

**Para qué sirve.** Una documentación con 22 operaciones y cientos de líneas de JSON no se revisa bien a ojo, y Swagger UI no avisa de casi nada.

**Por qué se ha hecho así en este proyecto.** Se escribió un pequeño script para **`jshell`**, la consola interactiva de Java que viene con el JDK: permite ejecutar código Java sin crear un proyecto. El script lee `/v3/api-docs` con Jackson y, para cada operación, imprime su método y ruta, si es pública, sus códigos de respuesta y sus parámetros. Además comprueba que cada `$ref` apunta a algo que existe.

La primera auditoría encontró un **fallo real**. Las operaciones en las que se había declarado algún error con `@ApiResponse` habían **perdido su respuesta 200**. `GET /api/users/{id}` documentaba 404, 401, 400 y 500, pero no el usuario que devuelve cuando todo va bien. Motivo: springdoc solo genera la respuesta de éxito automática si el método no declara ninguna `@ApiResponse`.

La solución se probó **primero en un solo endpoint**: declarar `@ApiResponse(responseCode = "200", description = "OK")` y comprobar que springdoc sigue rellenando el esquema (`UserSummaryDto`) a partir del tipo que devuelve el método. Funcionó, y se aplicó al resto con un pequeño script de `awk` que inserta la línea antes del primer error de cada método. Así no hubo que editar 12 sitios a mano. La auditoría reveló un segundo detalle: el contenido se anunciaba como `*/*`. Se corrigió con `springdoc.default-produces-media-type: application/json`.

**Cómo funciona conceptualmente.** Resultado de la auditoría final:
- **22 operaciones**, todas con su respuesta de éxito: 18 con 200 y contenido `application/json`, y los 4 `DELETE` con 204 sin cuerpo.
- **28 referencias `$ref`**, ninguna rota.
- **Solo 3 operaciones públicas:** registro, login y `health`.

**Ejemplo aislado:**

```bash
jshell --class-path jackson.jar script.jsh   # ejecutar Java como un script, sin compilar un proyecto
```

**Ejemplo en el proyecto** (fragmento de la salida de la auditoría):

```
POST   /api/auth/login                          PUBLICA     [200, 401, 429, 400, 500]      []
GET    /api/groups/{groupId}/ranking            jwt(global) [200, 403, 401, 400, 500]      [groupId*, page, size, sort]
DELETE /api/groups/{id}/members/{userId}        jwt(global) [204, 403, 404, 409, 401, 400, 500] [id*, userId*]
```

---

## 10. Un test de contrato para la documentación

**Qué es.** Un **test de contrato** comprueba que la "forma" pública de un sistema cumple unas reglas, no su lógica interna. Aquí, el contrato es la propia especificación OpenAPI.

**Para qué sirve.** El fallo de la sección 9 es de los que **reaparecen**: el próximo endpoint que alguien anote con un `@ApiResponse` de error perderá su 200 sin que nadie lo note. Una auditoría manual se hace una vez; un test se ejecuta en cada push gracias a la CI (Fase 11).

**Por qué se ha usado en este proyecto.** `ApiDocsIntegrationTest` convierte la auditoría en cinco comprobaciones automáticas:
1. Swagger UI responde sin token.
2. La especificación tiene título, el esquema `bearerAuth` y el esquema `ErrorResponse`.
3. **Cada operación** tiene al menos una respuesta 2xx.
4. Solo registro, login y `health` son públicas, y todas las demás documentan el 401.
5. Ningún `$ref` está roto. El test recorre el JSON de forma **recursiva** buscando cada clave `$ref`.

**Experimento de control.** Se quitó temporalmente el 200 de `GET /api/users/{id}`, es decir, se reprodujo el fallo de la sección 9. El test falló y **nombró la operación exacta**:

```
[operaciones sin respuesta 2xx]
Expecting empty but was: ["GET /api/users/{id}"]
```

Después se restauró el archivo, idéntico.

**Cómo funciona conceptualmente.** El test pide `/v3/api-docs` por MockMvc a la aplicación completa (el mismo contexto y contenedor que el resto de tests de integración) y lo analiza con el `JsonMapper` de Jackson 3 que ya usa Spring. En Jackson 3 algunos métodos cambiaron de nombre respecto a la versión 2 que usó el script de `jshell`: `properties()` en lugar de `fields()`, `propertyNames()` en lugar de `fieldNames()` y `asString()` en lugar de `asText()`.

**Ejemplo aislado:**

```java
@Test
void todasLasOperacionesTienenSummary() {
    forEachOperation((name, op) -> assertThat(op.has("summary")).as(name).isTrue());
}
```

**Ejemplo en el proyecto** ([`ApiDocsIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/ApiDocsIntegrationTest.java)):

```java
@Test
void cadaOperacion_documentaUnaRespuestaDeExito() {
    List<String> withoutSuccess = new ArrayList<>();
    forEachOperation((name, operation) -> {
        boolean hasSuccess = operation.get("responses").propertyNames().stream().anyMatch(code -> code.startsWith("2"));
        if (!hasSuccess) {
            withoutSuccess.add(name);
        }
    });
    assertThat(withoutSuccess).as("operaciones sin respuesta 2xx").isEmpty();
}
```

---

## Resumen de conceptos nuevos

1. OpenAPI (el formato estándar que describe una API) frente a Swagger UI (la página que lo muestra y permite probarla).
2. Documentación *code-first* con springdoc: qué deduce solo del código (incluido ocultar `@AuthenticationPrincipal`) y qué hay que contarle.
3. Una dependencia fuera del BOM: comprobar en Maven Central la última versión y contra qué Spring Boot está compilada, fijar la versión en una propiedad y descartar conflictos.
4. Anotaciones de documentación (`@Tag`, `@Operation`, `@ApiResponse`, `@Parameter`) en inglés, sin cambiar la lógica, y la atribución obligatoria a TMDB.
5. Componentes reutilizables y `$ref` (7 respuestas de error comunes, y el esquema `ErrorResponse` registrado a mano).
6. La seguridad en la documentación: esquema Bearer JWT, requisito global y `security: []` en las rutas públicas, y por qué publicar la documentación no debilita la API.
7. `OpenApiCustomizer` para aplicar reglas comunes (401, 400, 500, rutas públicas) a todas las operaciones sin pisar lo específico.
8. `@ParameterObject` y cómo la documentación generada reveló que `pageable` estaba mal descrito.
9. Auditar la especificación generada (script de `jshell`), el 200 que desaparecía al declarar errores y el tipo de contenido `*/*`.
10. Un test de contrato de la documentación, con su experimento de control.
