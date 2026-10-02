# Fase 3 — Teoría: conceptos nuevos respecto a las Fases 1 y 2

Este documento recoge **solo** los conceptos de programación que aparecen por primera vez en la Fase 3 (integración con TMDb y caché local de `Movie`), comparando el código de la Fase 3 (commit `799173f`) contra el de la Fase 2 (commit `5bb63fd`) y la Fase 1 (commit `7249569`).

No se repiten aquí: entidades JPA básicas, DTOs como `record`, Bean Validation, `@Service`/inyección por constructor, la jerarquía `ApiException`/`@RestControllerAdvice`, Spring Security + JWT, `@Value` para leer propiedades de `application.yml`, gestión de secretos vía variable de entorno con placeholder (`${VARIABLE:valor_por_defecto}` — ya se usó en la Fase 1 para `JWT_SECRET` y en la Fase 3 solo se repite para `TMDB_API_KEY`), relaciones `@ManyToOne`/`@Enumerated`, `@Transactional` como mecanismo básico, autorización contextual, paginación con `Pageable`/`Page`, genéricos en `PageResponse<T>`, ni las técnicas de test con Mockito/AssertJ ya vistas (`@Mock`, `@InjectMocks`, `verify`, `ArgumentCaptor`, `assertThatThrownBy`). Todo eso ya se explicó en `FASE_1_TEORIA.md`/`FASE_2_TEORIA.md` (o, en el caso del patrón de secretos, se comprobó expresamente en el `application.yml` de la Fase 1 antes de descartarlo como "nuevo").

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. `@Component` frente a `@Service`: estereotipos de Spring

**Qué es.** Spring tiene varias anotaciones para marcar una clase como "bean gestionado por el contenedor": `@Component`, `@Service`, `@Repository`, `@Controller`/`@RestController`. Todas ellas están, por debajo, meta-anotadas con `@Component` — funcionalmente son intercambiables a efectos de que Spring las detecte y las registre.

**Para qué sirve.** La diferencia entre ellas no es técnica, es **semántica**: le dicen a quien lee el código a qué capa de la arquitectura pertenece esa clase, sin que el compilador lo obligue.

**Por qué se ha usado en este proyecto.** Hasta la Fase 2, todas las clases de lógica de negocio del proyecto (`AuthService`, `GroupService`, `GroupMemberService`...) eran `@Service`, porque todas representan lógica de dominio. `TmdbClient` es la primera clase del proyecto que **no es lógica de negocio**, sino un adaptador de infraestructura: su única responsabilidad es saber hablar con una API externa. Por eso se marca con `@Component` (la anotación genérica), reservando `@Service` para las clases que sí representan un caso de uso de negocio como `MovieService`.

**Cómo funciona conceptualmente.** Durante el arranque, Spring escanea el classpath buscando clases anotadas con cualquiera de estos estereotipos y crea una instancia de cada una (un *bean*), gestionando sus dependencias. Usar uno u otro no cambia ese comportamiento; es documentación legible en el propio código.

**Ejemplo aislado:**

```java
@Component // infraestructura genérica: un cliente de un servicio externo, un conversor, una utilidad...
class EnviadorDeEmails { }

@Service // lógica de negocio del dominio
class PedidoService { }
```

**Ejemplo en el proyecto** ([`TmdbClient.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/TmdbClient.java) frente a [`MovieService.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/MovieService.java)):

```java
@Component
public class TmdbClient { /* ... sabe hablar con la API de TMDb ... */ }
```

```java
@Service
public class MovieService { /* ... orquesta la lógica de negocio de "buscar"/"cachear" una película ... */ }
```

---

## 2. Visibilidad de paquete (*package-private*) en clases de nivel superior

**Qué es.** En Java, si declaras una clase (o un `record`) de nivel superior **sin** ningún modificador de acceso (`public`, `private`...), su visibilidad por defecto es *package-private*: solo se puede usar desde clases que estén en el **mismo paquete**. Desde fuera de ese paquete, ni siquiera se puede importar.

**Para qué sirve.** Marcar, al nivel del propio lenguaje (no solo por convención), que un tipo es un detalle interno de implementación y nadie fuera de su paquete debería depender de él.

**Por qué se ha usado en este proyecto.** Todas las clases y DTOs de las Fases 1 y 2 (`RegisterRequest`, `GroupDto`, `User`, `GroupMember`...) se declararon `public`, porque son parte del contrato de la API o entidades que otros módulos necesitan referenciar. `TmdbMovieResult` y `TmdbSearchResponse` son distintos: son el **formato exacto del JSON que devuelve TMDb**, no nuestro contrato (ese es `MovieDto`, que sí es `public`). Si se declarasen `public`, nada impediría que, por error, otro módulo del proyecto empezara a depender directamente de la forma del JSON de TMDb en vez de pasar por `MovieService`. Declarándolas sin modificador, el propio compilador impide ese error: solo el paquete `modules.movies` puede verlas.

**Cómo funciona conceptualmente.** Es el nivel de visibilidad más restrictivo después de `private` (que ni siquiera permitiría usarlas desde otra clase del mismo paquete). El orden de Java, de más a menos visible, es: `public` → *protected* → *(sin modificador, package-private)* → `private`.

**Ejemplo aislado:**

```java
// Fichero Interno.java
class Interno { // sin "public": solo visible dentro de su propio paquete
    String detalle;
}

// En otro paquete:
import com.ejemplo.Interno; // ERROR DE COMPILACIÓN: Interno no es accesible
```

**Ejemplo en el proyecto** ([`TmdbMovieResult.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/TmdbMovieResult.java)):

```java
package com.sharebox.sharebox_api.modules.movies;

import com.fasterxml.jackson.annotation.JsonProperty;

record TmdbMovieResult( // sin "public": nadie fuera de modules.movies puede usar este tipo
        Long id,
        String title,
        @JsonProperty("poster_path") String posterPath,
        @JsonProperty("release_date") String releaseDate) {
}
```

---

## 3. Deserialización JSON con Jackson: `@JsonProperty` y propiedades desconocidas ignoradas

**Qué es.** Jackson es la librería (incluida automáticamente por Spring Boot) que convierte JSON a objetos Java y viceversa. `@JsonProperty("nombre_json")` le dice a Jackson "este campo de Java corresponde exactamente a esta clave del JSON", cuando los nombres no coinciden.

**Para qué sirve.** El JSON que devuelve TMDb usa `snake_case` (`poster_path`, `release_date`, `total_results`), que es la convención habitual en APIs REST de muchos lenguajes, mientras que Java usa `camelCase` (`posterPath`, `releaseDate`). Sin indicar nada, Jackson buscaría una clave JSON llamada literalmente `posterPath` y, al no encontrarla, dejaría ese campo en `null`.

**Por qué se ha usado en este proyecto.** Es la primera vez que el proyecto deserializa una respuesta JSON que **no hemos diseñado nosotros** (hasta ahora, todo el JSON que entraba en la aplicación eran DTOs de request definidos por nosotros mismos, con nombres de campo que ya elegimos en `camelCase` a propósito). Al depender de un formato externo que no controlamos, hace falta este "puente" explícito entre su convención de nombres y la nuestra.

Un efecto relacionado, que también es la primera vez que se observa en el proyecto: la respuesta real de TMDb trae **muchísimos más campos** de los que declaramos en `TmdbMovieResult` (presupuesto, géneros, duración, sinopsis...). Por defecto, el `ObjectMapper` que autoconfigura Spring Boot tiene desactivado `FAIL_ON_UNKNOWN_PROPERTIES`, así que Jackson simplemente **ignora** cualquier clave del JSON que no tenga un campo correspondiente en el record, en lugar de lanzar un error. Esto es justo lo que vimos al probar la búsqueda en vivo contra TMDb: nuestro `TmdbMovieResult` de 4 campos deserializó sin problema una respuesta real con decenas de campos.

**Cómo funciona conceptualmente.** Jackson usa reflexión para recorrer los componentes del `record` (o los setters de una clase normal) y, para cada uno, busca en el JSON una clave con el mismo nombre — o con el nombre indicado en `@JsonProperty` si está presente — y le asigna el valor convertido al tipo del campo (`String`, `Long`, etc.).

**Ejemplo aislado:**

```java
record Producto(
        String nombre,
        @JsonProperty("precio_centimos") int precioCentimos) {
}

// JSON real recibido de un proveedor externo:
// { "nombre": "Camiseta", "precio_centimos": 1999, "color_interno_proveedor": "X7" }
//
// Jackson rellena "nombre" y "precioCentimos" (via @JsonProperty) correctamente,
// e ignora silenciosamente "color_interno_proveedor" porque Producto no lo declara.
```

**Ejemplo en el proyecto** ([`TmdbSearchResponse.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/TmdbSearchResponse.java)):

```java
record TmdbSearchResponse(
        List<TmdbMovieResult> results,
        @JsonProperty("total_results") int totalResults) {
}
```

---

## 4. `RestClient`: consumir una API HTTP externa de forma síncrona

**Qué es.** `RestClient` es el cliente HTTP moderno de Spring (desde Spring Framework 6.1 / Spring Boot 3.2) para hacer peticiones **salientes** a otros servidores, con una API fluida (encadenada) y bloqueante/síncrona: el hilo que hace la llamada espera a que llegue la respuesta antes de continuar.

**Para qué sirve.** Hasta la Fase 2, esta aplicación solo había actuado como **servidor** HTTP (recibe peticiones de un cliente y responde). `TmdbClient` es la primera pieza del proyecto en la que nuestra propia aplicación actúa como **cliente** HTTP, llamando a un servidor ajeno (la API de TMDb) para obtener datos que no tenemos en nuestra base de datos.

**Por qué se ha usado en este proyecto (`RestClient` y no `WebClient`).** `WebClient` es el cliente HTTP equivalente para programación **reactiva** (no bloqueante, basado en `Mono`/`Flux` de Project Reactor), pensado para aplicaciones construidas sobre WebFlux. Este proyecto usa Spring MVC clásico y síncrono (`spring-boot-starter-webmvc`) en todas sus capas; introducir `WebClient` solo para esta única llamada obligaría a razonar en un paradigma de programación distinto (reactivo) en un único rincón del código, sin ningún beneficio real, ya que no hay nada más en la aplicación que sea no bloqueante. `RestClient` resuelve exactamente el mismo problema (llamar a una API HTTP) con una API síncrona, coherente con el resto del proyecto.

**Cómo funciona conceptualmente.** Se construye una sola vez un objeto `RestClient` (normalmente con una `baseUrl` fija), y cada petición se describe como una cadena de llamadas: verbo HTTP (`.get()`) → URI (`.uri(...)`) → ejecutar y obtener la respuesta (`.retrieve()`) → convertir el cuerpo de la respuesta al tipo Java deseado (`.body(MiClase.class)`, que usa Jackson por debajo, como en el concepto 3). La construcción de la URI con `uriBuilder.path(...).queryParam(...)` (en vez de concatenar strings a mano) es importante porque Spring se encarga de **codificar correctamente** los parámetros (por ejemplo, convertir espacios en `%20`), evitando URLs mal formadas si el usuario busca algo como `"spider man"`.

**Ejemplo aislado:**

```java
RestClient restClient = RestClient.builder()
        .baseUrl("https://api.ejemplo.com")
        .build();

Usuario usuario = restClient.get()
        .uri(uriBuilder -> uriBuilder.path("/usuarios/{id}").build(42))
        .retrieve()
        .body(Usuario.class); // Jackson convierte el JSON de la respuesta en un objeto Usuario
```

**Ejemplo en el proyecto** ([`TmdbClient.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/TmdbClient.java)):

```java
public TmdbSearchResponse search(String query, int tmdbPage) {
    return restClient.get()
            .uri(uriBuilder -> uriBuilder
                    .path("/search/movie")
                    .queryParam("api_key", apiKey)
                    .queryParam("query", query)
                    .queryParam("page", tmdbPage)
                    .queryParam("language", "es-ES")
                    .build())
            .retrieve()
            .body(TmdbSearchResponse.class);
}
```

---

## 5. Auto-configuración de Spring Boot y `NoSuchBeanDefinitionException` (el incidente real de esta fase)

**Qué es.** Spring Boot no registra todos los beans posibles de golpe: cada "starter" (`spring-boot-starter-...`) trae consigo, además de las librerías, unas clases de **auto-configuración** que solo se activan si detectan en el classpath lo que necesitan (por ejemplo, "si esto es una aplicación web Y hay un cliente HTTP disponible, registra un bean `RestClient.Builder`"). Si falta el starter adecuado, esa auto-configuración ni siquiera se evalúa, y el bean correspondiente simplemente no existe.

**Para qué sirve entenderlo.** Para poder diagnosticar un error muy habitual en Spring: `NoSuchBeanDefinitionException: No qualifying bean of type '...' available`, que no significa "hay un bug en tu código" sino, muy a menudo, "falta una dependencia en el `pom.xml`".

**Por qué se documenta esto en esta fase.** Al escribir `TmdbClient` inyectando un `RestClient.Builder` por constructor, la aplicación falló al arrancar (y los tests, al construir el contexto de Spring) con exactamente ese error. La causa, investigada durante la propia Fase 3, fue que en Spring Boot 4 el soporte de `RestClient` vive en su **propio starter** (`spring-boot-starter-restclient`), separado de `spring-boot-starter-webmvc` — el mismo patrón de modularización muy fina que ya habíamos descubierto en la Fase 0 con los starters de test (`spring-boot-starter-webmvc-test`, etc.), pero esta vez aplicado a código de producción, no solo de test, y entendido a un nivel más profundo (el mecanismo de auto-configuración condicional, no solo "estos nombres de artefacto existen").

**Cómo funciona conceptualmente.** Las clases de auto-configuración de Spring Boot están anotadas con condiciones como `@ConditionalOnClass(RestClient.class)`: "activa esta configuración solo si esta clase está en el classpath". Al añadir `spring-boot-starter-restclient` al `pom.xml`, se incorpora tanto la clase `RestClient` como su auto-configuración asociada, que registra el bean `RestClient.Builder` que `TmdbClient` necesita.

**Ejemplo aislado** (el mismo tipo de error, con otra dependencia cualquiera):

```
org.springframework.beans.factory.NoSuchBeanDefinitionException:
No qualifying bean of type 'javax.sql.DataSource' available
```
→ Diagnóstico habitual: falta el starter de base de datos correspondiente (`spring-boot-starter-data-jpa`, un driver JDBC...) en el `pom.xml`, no que el código que pide ese bean esté mal escrito.

**Ejemplo en el proyecto** — el fragmento añadido a [`pom.xml`](pom.xml) que resolvió el error:

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-restclient</artifactId>
</dependency>
```

---

## 6. Traducir una excepción de infraestructura externa a una excepción de dominio

**Qué es.** Cuando `RestClient` recibe una respuesta HTTP de error (4xx o 5xx), por defecto no te devuelve un objeto con un código de error: **lanza una excepción**. Para respuestas 4xx lanza subclases de `HttpClientErrorException` (por ejemplo, `HttpClientErrorException.NotFound` para un 404); para 5xx, subclases de `HttpServerErrorException`.

**Para qué sirve.** Permite reaccionar de forma distinta según qué le respondió el servicio externo, sin tener que inspeccionar manualmente un código numérico.

**Por qué se ha usado en este proyecto.** Es la primera vez que el código captura una excepción que no se origina en **nuestra** base de datos o **nuestra** validación, sino en la llamada de red a un tercero. Si un `tmdbId` no existe en TMDb, `GET /movie/{id}` responde 404, y sin capturarlo, esa excepción de infraestructura (`HttpClientErrorException.NotFound`, con un mensaje técnico sobre HTTP) se escaparía tal cual hasta el `GlobalExceptionHandler`, donde caería en el manejador genérico de la Fase 1 como un 500 "error inesperado" — técnicamente no se filtra información sensible, pero es un código y un mensaje equivocados para lo que realmente pasó ("esa película no existe", no "ha habido un fallo interno"). En vez de eso, se captura esa excepción concreta en el punto exacto donde ocurre y se traduce a algo que el resto de la aplicación ya entiende: un `Optional` vacío, que a su vez `MovieService` convierte en la `ResourceNotFoundException` (404) ya definida desde la Fase 1.

**Cómo funciona conceptualmente.** Es una aplicación más del principio ya usado en Fases anteriores para violaciones de constraints de base de datos (`DataIntegrityViolationException` → nuestras propias excepciones): capturar la excepción "técnica" de una capa de infraestructura lo antes posible y traducirla a algo expresado en el lenguaje del dominio, para que el resto del código nunca necesite saber que, por debajo, hay una llamada HTTP.

**Ejemplo aislado:**

```java
try {
    return restClient.get().uri("/recurso/{id}", id).retrieve().body(Recurso.class);
} catch (HttpClientErrorException.NotFound ex) {
    return null; // o un Optional.empty(), o una excepción propia del dominio
}
```

**Ejemplo en el proyecto** ([`TmdbClient.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/TmdbClient.java)):

```java
public Optional<TmdbMovieResult> getById(Long tmdbId) {
    try {
        TmdbMovieResult result = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/movie/{id}")
                        .queryParam("api_key", apiKey)
                        .queryParam("language", "es-ES")
                        .build(tmdbId))
                .retrieve()
                .body(TmdbMovieResult.class);
        return Optional.ofNullable(result);
    } catch (HttpClientErrorException.NotFound ex) {
        return Optional.empty();
    }
}
```

Y cómo se traduce, un nivel más arriba, a la excepción de dominio ya conocida ([`MovieService.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/MovieService.java)):

```java
private Movie createFromTmdb(Long tmdbId) {
    TmdbMovieResult details = tmdbClient.getById(tmdbId)
            .orElseThrow(() -> new ResourceNotFoundException("No existe ninguna película en TMDb con id " + tmdbId));
    // ...
}
```

---

## 7. `@Transactional` envolviendo una llamada de red (ampliación de un concepto ya visto)

Esto **amplía** el concepto de `@Transactional` ya documentado en `FASE_2_TEORIA.md`, no lo repite desde cero: lo nuevo aquí es *qué* se ejecuta dentro de la transacción.

**Qué cambia respecto a la Fase 2.** En la Fase 2, `@Transactional` envolvía únicamente operaciones locales contra PostgreSQL (dos `save()` seguidos). En `MovieService.findOrCreateByTmdbId`, el método sigue siendo `@Transactional`, pero ahora, **dentro** de esa transacción, puede ejecutarse una llamada de red completa a TMDb (`tmdbClient.getById(...)`) antes del `save()` final.

**Por qué es relevante señalarlo (y no solo aplicarlo sin más).** Mantener abierta una transacción de base de datos (que normalmente retiene una conexión del *pool* de conexiones) mientras se espera la respuesta de un servicio externo que puede tardar, fallar o quedarse colgado, es una práctica con un coste real: esa conexión no está disponible para ninguna otra petición mientras tanto. Con poco tráfico (el caso de este proyecto por ahora) no es un problema, pero es importante entender la razón, no solo copiar la anotación: en un sistema con más carga, la solución habitual sería separar "llamar a TMDb" (sin transacción) de "guardar el resultado" (con una transacción corta, solo para el `save()`).

**Ejemplo en el proyecto** ([`MovieService.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/MovieService.java)):

```java
@Transactional
public Movie findOrCreateByTmdbId(Long tmdbId) {
    return movieRepository.findByTmdbId(tmdbId)
            .orElseGet(() -> createFromTmdb(tmdbId)); // puede implicar una llamada HTTP a TMDb aquí dentro
}
```

---

## 8. Capa de traducción frente a un sistema externo (aislar el "modelo ajeno" del modelo propio)

**Qué es.** Un patrón arquitectónico (no una clase ni una anotación concreta de Spring) que consiste en concentrar en un único punto del código todo el conocimiento sobre la forma de los datos de un sistema externo, de modo que el resto de la aplicación nunca interactúa directamente con ese formato ajeno, sino solo con los tipos propios del proyecto.

**Para qué sirve.** Si TMDb cambiara mañana el nombre de un campo en su JSON, o incluso si se decidiera sustituir TMDb por otro proveedor de catálogo de películas, en un diseño así el cambio quedaría contenido dentro de `modules.movies` (en `TmdbClient` y los records `Tmdb*`), sin tocar `PostService` ni ningún otro módulo que vaya a usar `MovieService.findOrCreateByTmdbId(...)` a partir de la Fase 4.

**Por qué se ha usado en este proyecto.** Esta fase es la primera que integra un sistema externo, así que es la primera vez que este patrón tiene sentido aplicarlo. Es, en realidad, la combinación de varios de los conceptos anteriores de este documento trabajando juntos con ese propósito concreto:
- Los records `TmdbMovieResult`/`TmdbSearchResponse` (conceptos 2 y 3) existen solo para hablar el idioma de TMDb, y son invisibles fuera de su paquete.
- `TmdbClient` (concepto 4) es el único punto de la aplicación que sabe que "detrás" hay una llamada HTTP a `api.themoviedb.org`.
- `MovieService` solo conoce `MovieDto` (el contrato ya definido en la Sección 11 de la spec) y la entidad `Movie` — nunca un `TmdbMovieResult`.

**Cómo se ve en el proyecto.** Fíjate en que ningún método público de `MovieService` ([`MovieService.java`](src/main/java/com/sharebox/sharebox_api/modules/movies/MovieService.java)) devuelve ni recibe un tipo `Tmdb*`: la traducción ocurre siempre dentro de métodos privados como `toSearchResultDto`:

```java
private MovieDto toSearchResultDto(TmdbMovieResult result) {
    // id = null: todavía no está cacheada en nuestra tabla movies
    return new MovieDto(null, result.id(), result.title(), toPosterUrl(result.posterPath()), extractYear(result.releaseDate()));
}
```

`MovieController`, `PostService` (en la próxima fase) o cualquier test de `MovieService` solo necesitan conocer `MovieDto` — nunca tendrán que saber que, por debajo, esos datos vinieron de TMDb con nombres de campo en inglés y en `snake_case`.

---

## Resumen de conceptos nuevos

1. `@Component` frente a `@Service`: mismo mecanismo, distinto significado semántico según la capa (infraestructura vs. dominio).
2. Visibilidad de paquete (*package-private*) en clases/records de nivel superior, para ocultar tipos que son puro detalle de implementación.
3. Deserialización JSON con Jackson: `@JsonProperty` para mapear `snake_case` externo a `camelCase` de Java, y el comportamiento por defecto de ignorar propiedades JSON desconocidas.
4. `RestClient`: cliente HTTP síncrono de Spring para consumir APIs externas (y por qué no `WebClient` en un proyecto no reactivo).
5. Auto-configuración condicional de Spring Boot y cómo diagnosticar un `NoSuchBeanDefinitionException` causado por un starter que falta (`spring-boot-starter-restclient`).
6. Traducir una excepción de infraestructura externa (`HttpClientErrorException.NotFound`) a una excepción de dominio propia, en el punto exacto donde se origina.
7. `@Transactional` envolviendo una llamada de red externa: el mismo mecanismo de la Fase 2, con el trade-off de mantener una conexión de BD abierta durante una llamada potencialmente lenta.
8. Capa de traducción frente a un sistema externo: aislar el modelo ajeno (TMDb) del modelo propio del proyecto (`MovieDto`/`Movie`), combinando los conceptos anteriores con un propósito arquitectónico común.
