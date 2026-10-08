# Fase 9 — Teoría: conceptos nuevos respecto a las Fases 1-8

Este documento recoge **solo** los conceptos que aparecen por primera vez en la Fase 9 (configuración por entornos, secretos obligatorios y CORS), comparando el código de la Fase 9 (commit `473f2ca`) contra el de la Fase 8 (`a8e1619`) y las fases anteriores. Es la primera fase del plan de cierre del proyecto como portfolio.

No se repiten aquí: `@Value` para leer propiedades ni la sintaxis `${VARIABLE:valor_por_defecto}` para leer variables de entorno (desde las Fases 1 y 3), por qué la API key de TMDb no se escribe en el código (Fase 3), Spring Security y su cadena de filtros (Fases 1 y 8), MockMvc ni el experimento de control (Fases 7 y 8), que aquí se reutiliza.

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. *Fail fast*: un secreto sin valor por defecto

**Qué es.** "Fallar pronto" consiste en hacer que un error de configuración detenga la aplicación **al arrancar**, con un mensaje claro, en lugar de dejar que arranque en un estado incorrecto y falle (o, peor, funcione mal) más tarde.

**Para qué sirve.** Convierte un error **silencioso** en uno **ruidoso**: lo descubre quien despliega, en el momento de desplegar, y no un usuario semanas después.

**Por qué se ha usado en este proyecto.** Hasta la Fase 8 la configuración decía:

```yaml
secret: ${JWT_SECRET:dev-only-secret-key-change-me-please-32-bytes-minimum!!}
```

Si alguien desplegaba olvidándose de `JWT_SECRET`, la aplicación arrancaba sin quejarse con un secreto que **está publicado en GitHub**. Con él, cualquiera podría firmar un token que diga "soy el usuario 1" y la API lo aceptaría. Quitando el valor por defecto (`${JWT_SECRET}`), sin la variable la aplicación no arranca.

**Un detalle importante sobre Git.** Borrar el valor del archivo no lo borra del **historial**: sigue en los commits de las Fases 1-8 y cualquiera puede leerlo. Por eso un secreto que ha llegado a estar en un repositorio se considera comprometido para siempre y no se reutiliza jamás. Aquí no es un problema real, porque ese valor nunca protegió nada en producción y ya no se usa en ningún sitio.

**Cómo funciona conceptualmente.** Al arrancar, Spring resuelve `${JWT_SECRET}`. Si la variable no existe y no hay valor tras los dos puntos, no tiene nada que poner y lanza una excepción, y la aplicación se detiene. Hay además una segunda red de seguridad, que no es nuestra: la librería jjwt rechaza claves de menos de 256 bits (32 bytes) con `WeakKeyException`.

**Ejemplo aislado:**

```yaml
pagos:
  api-key: ${PAGOS_API_KEY}            # sin ":" -> obligatoria
  timeout-segundos: ${PAGOS_TIMEOUT:5} # con ":" -> opcional, 5 por defecto
```

**Ejemplo en el proyecto** ([`application.yml`](src/main/resources/application.yml)), y lo que se midió al arrancar el jar:

```yaml
app:
  jwt:
    # Sin valor por defecto a propósito: la aplicación no arranca si falta JWT_SECRET (mínimo 32 bytes).
    secret: ${JWT_SECRET}
```

```
sin JWT_SECRET        -> Could not resolve placeholder 'JWT_SECRET' in value "${JWT_SECRET}"
JWT_SECRET=corto      -> WeakKeyException: The specified key byte array is 40 bits which is not secure enough...
```

---

## 2. El patrón `.env` / `.env.example` / `.gitignore`

**Qué es.** Una convención muy extendida para manejar variables de entorno en desarrollo:

- **`.env`**: archivo local con los valores reales (secretos incluidos). Está en `.gitignore`, así que **nunca** se sube.
- **`.env.example`**: copia del anterior con los **nombres** de las variables y comentarios, pero sin valores secretos. Este **sí** se sube y sirve de documentación.

**Para qué sirve.** Quien clone el repositorio sabe exactamente qué tiene que configurar (`cp .env.example .env` y rellenar) sin que ningún secreto llegue nunca a Git.

**Por qué se ha usado en este proyecto.** La API necesita ya hasta ocho variables (`JWT_SECRET`, `TMDB_API_KEY`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `SPRING_PROFILES_ACTIVE`, `CORS_ALLOWED_ORIGINS`, `PORT`). Sin una lista documentada, es fácil olvidar alguna. Además, la Fase 14 (`docker compose`) leerá ese `.env` directamente.

**Cómo funciona conceptualmente.** Git no sube lo que `.gitignore` le dice que ignore. Se puede comprobar con `git check-ignore -v .env`, que responde con la línea de `.gitignore` que lo ignora; es lo que hicimos en la verificación. Spring Boot **no** lee `.env` por sí mismo: lo leerán Docker Compose u otras herramientas que exporten esas variables antes de arrancar la aplicación.

**Ejemplo aislado:**

```bash
# .gitignore
.env

# .env.example (versionado)
STRIPE_SECRET_KEY=
DATABASE_URL=postgres://localhost:5432/tienda
```

**Ejemplo en el proyecto** ([`.env.example`](.env.example)):

```bash
# Clave para firmar los JWT. Mínimo 32 bytes. Genera una, p. ej.: openssl rand -base64 48
JWT_SECRET=
```

---

## 3. Propiedades solo para los tests: `@SpringBootTest(properties = ...)`

**Qué es.** Un test que arranca el contexto de Spring puede **añadir o sustituir** propiedades de configuración solo para él, sin tocar `application.yml` ni el entorno.

**Para qué sirve.** Para dar a los tests valores fijos y predecibles, independientes de la máquina donde se ejecuten.

**Por qué se ha usado en este proyecto.** Al hacer obligatorio `JWT_SECRET`, `contextLoads` dejó de pasar: el experimento confirmó que fallaba con el mismo `Could not resolve placeholder`. El test necesita **un** secreto para poder arrancar la aplicación, pero no uno real. Se le da uno de prueba que solo firma tokens dentro de los tests, así que puede estar en el repositorio sin riesgo. La suite completa pasó **sin** `JWT_SECRET` en el entorno: es lo que ocurrirá en la integración continua (Fase 11).

**Cómo funciona conceptualmente.** Las propiedades declaradas así tienen más prioridad que `application.yml` y que las variables de entorno. Al definir `app.jwt.secret` directamente, Spring ya no necesita resolver `${JWT_SECRET}`.

**Ejemplo aislado:**

```java
@SpringBootTest(properties = {"pagos.api-key=clave-falsa-de-test", "pagos.timeout-segundos=1"})
class PagosIntegrationTest { ... }
```

**Ejemplo en el proyecto** ([`ShareboxApiApplicationTests.java`](src/test/java/com/sharebox/sharebox_api/ShareboxApiApplicationTests.java)):

```java
@SpringBootTest(properties = "app.jwt.secret=test-only-secret-key-at-least-32-bytes-long")
class ShareboxApiApplicationTests { ... }
```

---

## 4. Perfiles de Spring: `application-{perfil}.yml`

**Qué es.** Un perfil es un nombre (`prod`, `demo`, `test`...) que activa un conjunto de configuración adicional. Si está activo el perfil `prod`, Spring carga primero `application.yml` y **encima** `application-prod.yml`. Las claves repetidas toman el valor del perfil y el resto se hereda. Los perfiles se activan con la variable `SPRING_PROFILES_ACTIVE`.

**Para qué sirve.** Para tener un único jar que se comporta distinto según dónde se ejecute, sin recompilar ni mantener copias de la configuración.

**Por qué se ha usado en este proyecto.** En local conviene la comodidad: valores por defecto de la base de datos (los del `docker-compose.yml`, que no son secretos reales) y el SQL visible en el log para aprender y depurar. En producción conviene lo contrario: ningún valor por defecto, y no volcar cada consulta (genera ruido y puede mostrar datos). El perfil `prod` cambia exactamente esas claves.

**Cómo funciona conceptualmente.** Verificado al arrancar el jar con `SPRING_PROFILES_ACTIVE=prod`: el log muestra `The following 1 profile is active: "prod"`, y tras una petición hubo **0** líneas de SQL. Con el perfil por defecto hubo 1 por consulta.

**Ejemplo aislado:**

```yaml
# application.yml          (común)
logging.level.root: INFO
tienda.descuento-max: 10

# application-dev.yml      (solo con SPRING_PROFILES_ACTIVE=dev)
logging.level.root: DEBUG  # sustituye a INFO; descuento-max sigue siendo 10
```

**Ejemplo en el proyecto** ([`application-prod.yml`](src/main/resources/application-prod.yml)):

```yaml
spring:
  datasource:
    url: ${DB_URL}
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
  jpa:
    show-sql: false
```

---

## 5. Placeholders sin resolver: `@Value` frente a las propiedades de Spring Boot

**Qué es.** Un hallazgo de esta fase. Spring trata **de forma distinta** un `${VARIABLE}` que no se puede resolver según quién lea la propiedad:

- Si la lee un **`@Value`** (como `app.jwt.secret` en `JwtService`), la aplicación se detiene con `Could not resolve placeholder`.
- Si la lee la **configuración automática de Spring Boot**, que asocia grupos de propiedades a objetos (como `spring.datasource.*`), el placeholder se deja **como texto literal**, y el valor pasa a ser la cadena `"${DB_URL}"`.

**Para qué sirve saberlo.** Para no suponer que "sin valor por defecto" implica siempre un mensaje claro.

**Por qué es relevante en este proyecto.** En `prod` sin `DB_URL`, la aplicación **no arranca**, pero el mensaje fue `'url' must start with "jdbc"`: la URL era literalmente `"${DB_URL}"`. El objetivo de seguridad se cumple igualmente, porque nunca se usa en silencio un valor inseguro. Un `DB_PASSWORD` ausente se convertiría en la contraseña literal `"${DB_PASSWORD}"`, que Postgres rechazaría. Lo que se pierde es la **claridad** del mensaje. Se dejó así a propósito, para no añadir código de validación extra.

**Cómo funciona conceptualmente.** Las propiedades de Spring Boot se cargan con un resolvedor configurado para **ignorar** los placeholders que no puede resolver, mientras que `@Value` usa uno estricto. Es una decisión de diseño del framework, no un error.

**Ejemplo aislado:**

```java
@Value("${API_KEY}") String apiKey;   // falta API_KEY -> la app no arranca, mensaje explícito

// spring.datasource.url: ${DB_URL}   // falta DB_URL -> url = "${DB_URL}" -> falla después, al usarla
```

**Ejemplo en el proyecto:** la prueba C de la verificación (`SPRING_PROFILES_ACTIVE=prod` sin variables de base de datos) terminó con `java.lang.IllegalArgumentException: 'url' must start with "jdbc"`.

---

## 6. De texto a lista: la conversión de tipos de Spring

**Qué es.** Las variables de entorno siempre son **texto**. Cuando un `@Value` declara otro tipo (`int`, `Duration`, `List<String>`...), Spring convierte el texto con su `ConversionService`. Para una lista, separa por comas y recorta los espacios de cada elemento.

**Para qué sirve.** Para recibir directamente el tipo que el código necesita, sin trocear el texto a mano.

**Por qué se ha usado en este proyecto.** `CORS_ALLOWED_ORIGINS` admite varios orígenes. `CorsConfig` recibe un `List<String>`, y quería **comprobar**, no suponer, dos casos frontera: que `"a, b"` (con espacio tras la coma) da dos orígenes limpios, y que la variable vacía da una lista **vacía**, no una lista con un elemento `""`.

**Cómo funciona conceptualmente.** El test usa `DefaultConversionService`, la misma familia de conversores que aplica `@Value`, y lo verifica directamente. En vivo, el segundo origen tras la coma y el espacio recibió sus cabeceras CORS correctamente.

**Ejemplo aislado:**

```java
@Value("${tienda.paises}") List<String> paises;   // TIENDA_PAISES="ES, PT, FR" -> [ES, PT, FR]
```

**Ejemplo en el proyecto** ([`CorsConfigTest.java`](src/test/java/com/sharebox/sharebox_api/shared/security/CorsConfigTest.java)):

```java
List<String> two = conversion.convert("https://a.example, https://b.example", List.class);
List<String> empty = conversion.convert("", List.class);

assertThat(two).containsExactly("https://a.example", "https://b.example");
assertThat(empty).isEmpty();
```

---

## 7. Detrás de un proxy: `X-Forwarded-*` y el puerto `PORT`

**Qué es.** En la mayoría de plataformas de despliegue la aplicación no recibe las peticiones directamente. Delante hay un **proxy inverso** que acepta la conexión HTTPS del cliente y la reenvía a la aplicación, a menudo por HTTP. Para no perder la información original, el proxy añade cabeceras: `X-Forwarded-For` (IP real del cliente), `X-Forwarded-Proto` (`https`) y `X-Forwarded-Host`. Muchas plataformas indican además en qué puerto escuchar mediante la variable `PORT`.

**Para qué sirve.** Sin hacer caso a esas cabeceras, la aplicación cree que todas las peticiones vienen de la IP del proxy y por HTTP.

**Por qué se ha usado en este proyecto.** Prepara la Fase 12: el límite de intentos de login puede depender de la IP del cliente, y sin esto todas las IPs serían la del proxy. Por eso el perfil `prod` activa `server.forward-headers-strategy: framework` y el puerto sale de `${PORT:8080}`; lo probamos arrancando en el 8090.

**Cómo funciona conceptualmente.** Con esa opción, Spring añade un filtro que lee las cabeceras `X-Forwarded-*` y hace que `request.getRemoteAddr()`, `getScheme()` y similares devuelvan los valores originales. **Solo es seguro detrás de un proxy de confianza**, que sobrescribe esas cabeceras. Sin proxy, cualquier cliente podría enviar un `X-Forwarded-For` inventado para hacerse pasar por otra IP. Por eso se activa solo en `prod` y no en local.

**Ejemplo aislado:**

```
Cliente (IP 81.1.2.3) --HTTPS--> Proxy --HTTP--> App
                                   añade: X-Forwarded-For: 81.1.2.3
                                          X-Forwarded-Proto: https
```

**Ejemplo en el proyecto** ([`application-prod.yml`](src/main/resources/application-prod.yml)):

```yaml
server:
  forward-headers-strategy: framework
```

---

## 8. CORS: la política del mismo origen y la petición *preflight*

**Qué es.** Por seguridad, los navegadores aplican la **política del mismo origen**: el JavaScript de una página solo puede leer respuestas de su mismo origen (esquema + dominio + puerto). **CORS** (*Cross-Origin Resource Sharing*) es el mecanismo con el que un servidor autoriza a otros orígenes concretos. Cuando la petición no es "simple" (usa la cabecera `Authorization`, envía JSON o usa `PATCH`/`DELETE`, que es justo nuestro caso), el navegador envía antes una petición **preflight**: un `OPTIONS` con las cabeceras `Origin`, `Access-Control-Request-Method` y `Access-Control-Request-Headers`. Solo si el servidor responde autorizándolo, el navegador envía la petición real.

**Para qué sirve.** Impide que una web cualquiera que visites use tu sesión para llamar a otras APIs y leer las respuestas, mientras permite que **tu** frontend llame a **tu** API.

**Por qué se ha usado en este proyecto.** El frontend será un proyecto aparte, servido desde otro dominio. Sin CORS, el navegador bloquearía todas sus llamadas. Como aún no sabemos su dominio, los orígenes permitidos son configurables. Lo que se permite y por qué:
- **Solo los métodos y cabeceras que usa la API.**
- **`allowCredentials(false)`**, porque la autenticación va en la cabecera `Authorization`, no en cookies.
- **Un `max-age` de una hora**, para que el navegador no repita el *preflight* en cada petición.

**Cómo funciona conceptualmente.** CORS **solo lo aplican los navegadores**. curl, Postman u otro servidor lo ignoran, porque no ejecutan código de terceros ni tienen sesión de nadie que proteger. Por eso CORS no sustituye a la autenticación: la complementa. Resultados medidos:

| Petición | Resultado |
|---|---|
| *Preflight* desde un origen permitido | 200 + `Access-Control-Allow-Origin`, `-Methods`, `-Headers`, `-Max-Age` |
| *Preflight* desde un origen no permitido | 403 |
| Petición sin cabecera `Origin` (curl) | No le afecta (200 en `/api/health`) |
| `GET /api/users/me` sin token desde un origen permitido | 401 **con** `Access-Control-Allow-Origin`: el frontend puede leer el error |

**Ejemplo aislado:**

```http
OPTIONS /api/pedidos
Origin: https://mi-front.com
Access-Control-Request-Method: POST
Access-Control-Request-Headers: authorization, content-type

HTTP/1.1 200
Access-Control-Allow-Origin: https://mi-front.com
Access-Control-Allow-Methods: GET,POST
Access-Control-Allow-Headers: authorization, content-type
```

**Ejemplo en el proyecto** ([`CorsConfig.java`](src/main/java/com/sharebox/sharebox_api/shared/security/CorsConfig.java)):

```java
@Bean
CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(allowedOrigins);
    config.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
    config.setAllowCredentials(false);
    config.setMaxAge(3600L);

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", config);
    return source;
}
```

---

## 9. Configuración implícita del framework, descubierta con un experimento

**Qué es.** Muchas piezas de Spring se activan **solas** al detectar que existe cierto bean, sin que ninguna línea de tu configuración lo pida. Es cómodo, pero hace que leer tu código no baste para saber qué hace la aplicación.

**Para qué sirve saberlo.** Para no atribuir un comportamiento a la línea equivocada, y para decidir conscientemente si dejar explícito lo que el framework ya hace.

**Por qué es relevante en este proyecto.** Mi hipótesis era que, sin `.cors(Customizer.withDefaults())` en `SecurityConfig`, el *preflight* fallaría. El navegador no envía el token en el `OPTIONS`, así que Spring Security lo trataría como anónimo y respondería 401. El experimento de control (quitar la línea, recompilar, repetir el *preflight*) dio **200 con las cabeceras CORS**: la hipótesis era **falsa**. Inspeccionando Spring Security 7.1.1 (`javap`) apareció el motivo: `HttpSecurityConfiguration` tiene un método `applyCorsIfAvailable` que activa CORS automáticamente si existe un bean `CorsConfigurationSource`. Se restauró la línea, idéntica, y se decidió **dejarla explícita**, con un comentario que explica que es redundante. Es el mismo criterio de la spec de preferir lo explícito a la "magia" (el que llevó a la autorización por grupo frente a `@PreAuthorize`).

**Cómo funciona conceptualmente.** La lección general es de método: un experimento de control no solo confirma que algo funciona, también puede **refutar la explicación** de por qué funciona. Sin él, el comentario habría afirmado algo falso ("esta línea es la que activa CORS").

**Ejemplo aislado:**

```java
// Si declaras tu propio DataSource, Spring Boot deja de crear el suyo (configuración condicional),
// sin ninguna línea que diga "no crees el tuyo":
@Bean DataSource dataSource() { ... }
```

**Ejemplo en el proyecto** ([`SecurityConfig.java`](src/main/java/com/sharebox/sharebox_api/shared/security/SecurityConfig.java)):

```java
// Spring Security ya activa CORS solo al detectar el bean CorsConfigurationSource (CorsConfig);
// se deja explícito para que se vea en la cadena de seguridad.
.cors(Customizer.withDefaults())
```

---

## Resumen de conceptos nuevos

1. *Fail fast*: quitar el valor por defecto de un secreto para que su ausencia detenga el arranque, y por qué un secreto que ha estado en Git queda comprometido para siempre.
2. El patrón `.env` (local, ignorado) / `.env.example` (versionado, documenta) / `.gitignore`, y cómo comprobarlo con `git check-ignore`.
3. `@SpringBootTest(properties = ...)` para dar a los tests una configuración propia que no depende del entorno.
4. Perfiles de Spring (`application-{perfil}.yml`, `SPRING_PROFILES_ACTIVE`): un único jar con configuración distinta por entorno.
5. Placeholders sin resolver: `@Value` falla con un mensaje claro y las propiedades de Spring Boot dejan el texto literal, con un error menos claro más tarde.
6. Conversión de tipos de Spring: de un texto separado por comas a `List<String>`, y cómo verificar sus casos frontera.
7. Proxy inverso: cabeceras `X-Forwarded-*`, `forward-headers-strategy` (solo segura detrás de un proxy de confianza) y el puerto por la variable `PORT`.
8. CORS: política del mismo origen, petición *preflight*, qué cabeceras se autorizan y por qué no sustituye a la autenticación.
9. Configuración implícita del framework (`applyCorsIfAvailable`), descubierta al refutar una hipótesis con un experimento de control.
