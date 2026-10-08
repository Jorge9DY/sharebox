# Fase 10 — Teoría: conceptos nuevos respecto a las Fases 1-9

Este documento recoge **solo** los conceptos que aparecen por primera vez en la Fase 10 (tests de integración con Testcontainers), comparando el código de la Fase 10 (commit `01e05c7`) contra el de la Fase 9 (`75fbd24`) y las fases anteriores.

No se repiten aquí: los tests unitarios con Mockito (`@Mock`, `@InjectMocks`, `verify`...), MockMvc en modo *standalone* con `jsonPath` (Fase 8), `@SpringBootTest(properties = ...)` (Fase 9), el bloqueo pesimista y la carrera del último admin (Fase 7), ni el experimento de control (Fases 7-9). El esqueleto con `ExecutorService` y `CountDownLatch` apareció como ejemplo aislado en la Fase 7 (sección 8); aquí se explica solo lo que añade llevarlo a un test real.

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. Test unitario frente a test de integración

**Qué es.** Un **test unitario** prueba una clase aislada, sustituyendo sus colaboradores por mocks: es rápido y señala con precisión dónde está el fallo. Un **test de integración** prueba varias piezas reales **juntas**: la aplicación de Spring completa, la seguridad, las consultas SQL y la base de datos.

**Para qué sirve tener los dos.** Cada uno ve lo que el otro no puede ver. Un mock hace lo que le dices; no ejecuta SQL, no aplica las migraciones de Flyway, no pasa por los filtros de Spring Security y no bloquea filas.

**Por qué se ha usado en este proyecto.** Los 61 tests anteriores eran unitarios o de capa web aislada, y varios documentos ya señalaban sus límites:
- el test con `InOrder` de la Fase 7 no prueba que el bloqueo funcione;
- los tests MockMvc de la Fase 8 no prueban que el 401 esté conectado a Spring Security.

Esas dos cosas solo se habían comprobado **a mano**, en vivo. Ahora las comprueban tests que se repiten solos.

**Cómo funciona conceptualmente.** La proporción habitual es muchos tests unitarios y pocos de integración, porque los segundos son más lentos (aquí, unos 12 segundos frente a milisegundos) y, cuando fallan, cuesta más saber por qué. En este proyecto: 64 unitarios y 6 de integración.

**Ejemplo aislado:**

```java
// Unitario: ¿calcula bien el total con estos datos?        -> mock del repositorio
// Integración: ¿la consulta SQL real devuelve esos datos?  -> base de datos real
```

**Ejemplo en el proyecto:** [`ApiFlowIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/ApiFlowIntegrationTest.java) recorre registro → grupo → invitación → post → puntuación → ranking por HTTP, con JWT real y contra Postgres real.

---

## 2. Versiones gestionadas por un BOM

**Qué es.** Un **BOM** (*Bill of Materials*) es un `pom` que fija las versiones de un conjunto de librerías que se sabe que funcionan juntas. El proyecto hereda de `spring-boot-starter-parent`, que trae el BOM de Spring Boot (`spring-boot-dependencies`), y ese BOM importa a su vez el de Testcontainers. Por eso una dependencia puede declararse **sin `<version>`**: la versión la decide el BOM.

**Para qué sirve.** Para no elegir versiones a mano y acabar con combinaciones incompatibles.

**Por qué se ha usado en este proyecto.** El plan exigía comprobar la compatibilidad de Testcontainers con Spring Boot 4.1 **antes** de añadir nada. La comprobación consistió en leer el BOM de Spring Boot 4.1.1 que había en el repositorio local de Maven (`testcontainers.version` = **2.0.5**) y, después, el BOM de Testcontainers 2.0.5 para ver los nombres exactos de sus artefactos. Era importante porque la versión 2 **cambió nombres**: el módulo de Postgres pasó de llamarse `postgresql` a `testcontainers-postgresql`, y su clase se movió a `org.testcontainers.postgresql`. Escribir los nombres de memoria (de la versión 1) habría fallado.

**Cómo funciona conceptualmente.** La sección `<dependencyManagement>` de un BOM no añade dependencias al proyecto: solo dice "si alguien usa esta librería, que sea en esta versión". Las que realmente se usan son las de `<dependencies>`. Con `./mvnw dependency:tree` se ve qué versión acabó resolviéndose.

**Ejemplo aislado:**

```xml
<!-- Con un BOM importado, la versión se omite -->
<dependency>
    <groupId>org.testcontainers</groupId>
    <artifactId>testcontainers-postgresql</artifactId>
    <scope>test</scope>
</dependency>
```

**Ejemplo en el proyecto** ([`pom.xml`](pom.xml)), y lo que resolvió Maven:

```
+- org.springframework.boot:spring-boot-testcontainers:jar:4.1.1:test
+- org.testcontainers:testcontainers-postgresql:jar:2.0.5:test
\- org.testcontainers:testcontainers-junit-jupiter:jar:2.0.5:test
```

---

## 3. Testcontainers: una base de datos real y desechable

**Qué es.** Testcontainers es una librería que arranca contenedores de Docker **desde el propio test** y los destruye al terminar. Cada ejecución obtiene un Postgres **nuevo y vacío**, en un puerto libre elegido al azar.

**Para qué sirve.** Para probar contra el mismo motor de base de datos que en producción, sin depender de una base de datos instalada a mano ni de su estado previo.

**Por qué se ha usado en este proyecto.** Hasta la Fase 9, `contextLoads` necesitaba el Postgres de `docker compose` levantado y con datos acumulados de pruebas manuales. Para demostrar que eso ya no es así, la suite se ejecutó con ese Postgres **parado**: pasó igualmente. Además se usa la imagen `postgres:16`, la misma que en `docker-compose.yml`, para que los tests vean exactamente el mismo comportamiento de SQL.

**Cómo funciona conceptualmente.** En el log se ve todo el ciclo:
- Testcontainers arranca primero un contenedor auxiliar, **Ryuk**, que vigila el proceso de test y borra los contenedores aunque ese proceso muera a mitad.
- Después arranca `postgres:16` y espera a que acepte conexiones (unos 1,7 s).
- Flyway aplica `V1__init_schema.sql` sobre él.

Al terminar quedaron **0** contenedores. Solo hace falta tener Docker en marcha, ya no `docker compose`.

**Ejemplo aislado:**

```java
PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");
postgres.start();
String url = postgres.getJdbcUrl();   // p. ej. jdbc:postgresql://localhost:60371/test
```

**Ejemplo en el proyecto** (del log de la ejecución):

```
Creating container for image: testcontainers/ryuk:0.14.0
Creating container for image: postgres:16
Container postgres:16 started in PT1.6873179S
Container is started (JDBC URL: jdbc:postgresql://localhost:60371/test?loggerLevel=OFF)
```

---

## 4. `@ServiceConnection`: conectar Spring al contenedor sin configurar nada

**Qué es.** Una anotación de Spring Boot que, puesta sobre un bean de contenedor, hace que la aplicación se configure **automáticamente** para conectarse a él (URL, usuario y contraseña).

**Para qué sirve.** Sin ella, habría que leer el puerto aleatorio del contenedor y pasárselo a Spring a mano antes de que arranque el contexto.

**Por qué se ha usado en este proyecto.** El contenedor tiene un puerto distinto en cada ejecución y unas credenciales generadas, y las variables `DB_URL`, `DB_USERNAME` y `DB_PASSWORD` de la Fase 9 no las conocen. `@ServiceConnection` resuelve eso y tiene **prioridad** sobre las propiedades `spring.datasource.*`.

**Cómo funciona conceptualmente.** Spring Boot crea, a partir del contenedor, un objeto de "detalles de conexión" que su configuración automática de base de datos usa en lugar de leer las propiedades. Al declarar el contenedor como **bean**, Spring lo arranca al crear el contexto y lo para al cerrarlo.

**Ejemplo aislado:**

```java
@Bean
@ServiceConnection
MySQLContainer mysql() {
    return new MySQLContainer("mysql:8");   // la app se conecta sola a este MySQL
}
```

**Ejemplo en el proyecto** ([`TestcontainersConfiguration.java`](src/test/java/com/sharebox/sharebox_api/integration/TestcontainersConfiguration.java)):

```java
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer("postgres:16"); // misma versión que docker-compose.yml
    }
}
```

---

## 5. MockMvc sobre el contexto completo: `@AutoConfigureMockMvc`

**Qué es.** En la Fase 8, MockMvc en modo *standalone* montaba solo un controller y el `@RestControllerAdvice`, sin Spring Security. Con `@SpringBootTest` + `@AutoConfigureMockMvc`, MockMvc usa la **aplicación entera**: la cadena de filtros de seguridad, `JwtAuthFilter`, el entry point del 401, los servicios y los repositorios.

**Para qué sirve.** Para probar lo que el modo *standalone* no ve: que las piezas están **conectadas** entre sí.

**Por qué se ha usado en este proyecto.** En la Fase 8 se reconoció un límite: los tests *standalone* no demostraban que `JsonAuthenticationEntryPoint` estuviera registrado en Spring Security, y el 401 solo se comprobó en vivo. Ahora `sinToken_responde401ConFormatoJson` lo prueba atravesando la seguridad real.

**Cómo funciona conceptualmente.** Sigue sin haber servidor ni red: MockMvc entrega la petición directamente al `DispatcherServlet`, pero esta vez después de pasar por todos los filtros del contexto. En Spring Boot 4 la anotación está en `org.springframework.boot.webmvc.test.autoconfigure`; también se localizó en los jars antes de usarla.

**Ejemplo aislado:**

```java
@SpringBootTest
@AutoConfigureMockMvc
class PedidosIT {
    @Autowired MockMvc mockMvc;   // con seguridad, servicios y BD reales
}
```

**Ejemplo en el proyecto** ([`ApiFlowIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/ApiFlowIntegrationTest.java)):

```java
mockMvc.perform(get("/api/users/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
        .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
```

---

## 6. `@MockitoBean`: sustituir un bean dentro del contexto

**Qué es.** `@Mock` (Mockito puro) crea un objeto falso que tú pasas a mano a la clase que pruebas. `@MockitoBean` hace algo distinto: **reemplaza un bean dentro del contexto de Spring**, de modo que todo el que lo tenga inyectado (aquí `MovieService`) recibe el mock en su lugar.

**Para qué sirve.** Para aislar una dependencia **externa** en un test que, por lo demás, usa la aplicación real.

**Por qué se ha usado en este proyecto.** `TmdbClient` llama a una API de Internet que necesita una key secreta. Un test no debe depender de la red ni de un secreto, y la CI (Fase 11) no tendrá la key. Con `@MockitoBean`, cualquier llamada devuelve vacío en lugar de salir a Internet, y el test lo verifica al final con `verify(tmdbClient, never())...`.

**Una decisión de diseño que se respetó.** La forma obvia sería programar el mock para que devuelva una película falsa. No se puede: `TmdbMovieResult` es *package-private* desde la Fase 3, precisamente para que el modelo de TMDb no salga del módulo `movies`. En vez de abrir esa clase, el test **siembra** la película en la tabla `movies`. Así `findOrCreateByTmdbId` la encuentra en su caché sin llamar a TMDb, igual que ocurriría en producción con una película ya publicada antes.

**Ejemplo aislado:**

```java
@SpringBootTest
class FacturasIT {
    @MockitoBean PasarelaDePago pasarela;   // ningún cobro real durante los tests
}
```

**Ejemplo en el proyecto** ([`AbstractIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/AbstractIntegrationTest.java) y [`ApiFlowIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/ApiFlowIntegrationTest.java)):

```java
@MockitoBean
protected TmdbClient tmdbClient;
```

```java
if (movieRepository.findByTmdbId(MATRIX_TMDB_ID).isEmpty()) {
    movieRepository.save(new Movie(MATRIX_TMDB_ID, "The Matrix", null, 1999));
}
// ...
verify(tmdbClient, never()).getById(any());
```

---

## 7. La caché de contextos de Spring en los tests, y una clase base común

**Qué es.** Arrancar el contexto de Spring (y aquí, además, un contenedor de Docker) cuesta segundos. Por eso Spring **guarda** cada contexto arrancado y lo **reutiliza** en cualquier otra clase de test cuya configuración sea **exactamente la misma**: mismas anotaciones, mismas propiedades, mismos `@Import` y mismos `@MockitoBean`.

**Para qué sirve.** Para que diez clases de integración cuesten casi lo mismo que una.

**Por qué se ha usado en este proyecto.** Toda la configuración vive en `AbstractIntegrationTest` y las clases de integración solo heredan de ella. Si una sola declarase su propio `@MockitoBean`, su configuración sería distinta, tendría su propio contexto y arrancaría **otro** contenedor. Medido en la suite completa: **1** contenedor Postgres y **1** contexto de Spring para todas las clases. `contextLoads` tardó **0,029 s** porque el contexto ya estaba arrancado.

**Cómo funciona conceptualmente.** Spring calcula una "clave" a partir de toda la configuración del test y busca un contexto ya creado con esa clave. El contenedor, al ser un bean del contexto, vive mientras viva el contexto en caché.

**Ejemplo aislado:**

```java
@SpringBootTest @Import(InfraDeTest.class)
abstract class BaseIT { }

class PedidosIT extends BaseIT { }   // mismo contexto
class FacturasIT extends BaseIT { }  // mismo contexto (reutilizado)
```

**Ejemplo en el proyecto** ([`AbstractIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/AbstractIntegrationTest.java)):

```java
@SpringBootTest(properties = "app.jwt.secret=test-only-secret-key-at-least-32-bytes-long")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class AbstractIntegrationTest { ... }
```

---

## 8. Aislar los datos entre tests sin borrar la base de datos

**Qué es.** Si varios tests comparten una base de datos, el resultado de uno no debe depender de lo que hayan dejado los demás. Hay dos estrategias principales: **limpiar** después de cada test (borrar tablas o deshacer la transacción) o que cada test **cree datos que nadie más use**.

**Para qué sirve.** Para que los tests den el mismo resultado en cualquier orden y aunque se ejecuten juntos.

**Por qué se ha usado en este proyecto.** Aquí se eligió la segunda estrategia: cada test crea sus propios usuarios y grupos con nombres únicos (`ana1`, `beto2`...), y todas sus comprobaciones se refieren solo a ellos. La otra opción habitual, marcar el test con `@Transactional` para que Spring deshaga todo al final, **no sirve** para el test de concurrencia (sección 9): los otros hilos no verían datos sin confirmar. El contador es un `AtomicInteger` estático, seguro aunque lo usen varios hilos a la vez y compartido por todas las clases durante una ejecución. Como cada ejecución empieza con un contenedor vacío, no hay choques entre ejecuciones.

**Ejemplo aislado:**

```java
private static final AtomicInteger SEQ = new AtomicInteger();
String email = "cliente" + SEQ.incrementAndGet() + "@test.com";   // nunca se repite en la ejecución
```

**Ejemplo en el proyecto** ([`AbstractIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/AbstractIntegrationTest.java)):

```java
protected String unique(String prefix) {
    return prefix + SEQUENCE.incrementAndGet();
}
```

Para encadenar peticiones, el test lee valores de una respuesta JSON y los usa en la siguiente (el token, el id del grupo o del post) con `JsonPath.read(...)`. Es la misma sintaxis de `jsonPath` de la Fase 8, pero para **extraer** un valor en vez de comprobarlo.

---

## 9. Un test de concurrencia real: un hilo, una transacción

**Qué es (lo que añade a la Fase 7).** El esqueleto con `ExecutorService` y `CountDownLatch` ya se vio como ejemplo aislado. Llevarlo a un test real exige entender tres cosas:
- **Cada hilo tiene su propia transacción.** Spring asocia la transacción al **hilo** que entra en el método `@Transactional`. Dos hilos que llaman a `updateRole` abren dos transacciones independientes, igual que dos peticiones HTTP simultáneas. Por eso el test llama a los servicios inyectados (que pasan por el *proxy* de Spring), y por eso el método de test **no** es `@Transactional`.
- **`Future.get()`** espera a que termine cada hilo y, si dentro hubo una excepción inesperada, la relanza en el hilo del test, que falla en lugar de ignorarla. Las excepciones **esperadas** del perdedor de la carrera (`InsufficientRoleException` o `LastAdminException`) se capturan dentro.
- **La aserción cuenta resultados, no casos sueltos.** Tras 40 iteraciones, exige que **ningún** grupo haya quedado sin admins.

**Para qué sirve.** Para convertir en test automático algo que hasta ahora solo se había verificado a mano con un script de curl fuera del repositorio.

**Por qué se ha usado en este proyecto.** El bloqueo pesimista es la protección más delicada del proyecto, y un refactor futuro podría quitarlo sin que ningún test unitario lo notara.

**Cómo funciona conceptualmente.** Experimento de control: con el bloqueo desactivado, el test falló en 2 de 2 ejecuciones con **40 de 40** grupos sin admins. Con curl, en la Fase 7, fueron 4 de 40. La diferencia es que aquí los dos hilos esperan en el mismo `CountDownLatch` y arrancan en el mismo instante, sin la variabilidad de la red ni de HTTP, así que las dos transacciones se solapan siempre. Eso hace que el test **detecte el fallo de forma fiable**, en vez de "a veces".

**Ejemplo aislado:**

```java
Future<?> tarea = pool.submit(() -> { latch.await(); servicio.operar(); return null; });
latch.countDown();
tarea.get();   // si operar() lanzó una excepción no capturada, el test falla aquí
```

**Ejemplo en el proyecto** ([`LastAdminConcurrencyIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/LastAdminConcurrencyIntegrationTest.java)):

```java
CountDownLatch start = new CountDownLatch(1);
Future<?> aDemotesB = pool.submit(() -> demote(start, groupId, adminB, adminA));
Future<?> bDemotesA = pool.submit(() -> demote(start, groupId, adminA, adminB));
start.countDown(); // las dos degradaciones arrancan a la vez
aDemotesB.get();
bDemotesA.get();

long admins = groupMemberRepository.countByGroupIdAndRoleAndStatus(groupId, GroupRole.ADMIN, MemberStatus.ACTIVE);
```

---

## Resumen de conceptos nuevos

1. Test unitario frente a test de integración: qué ve cada uno y por qué hacen falta los dos.
2. Versiones gestionadas por un BOM, y por qué se comprobaron los nombres de Testcontainers 2 en su propio BOM antes de usarlos.
3. Testcontainers: un Postgres real y desechable por ejecución (puerto aleatorio, Ryuk, sin depender de `docker compose`).
4. `@ServiceConnection`: Spring se conecta solo al contenedor, con prioridad sobre `spring.datasource.*`.
5. `@AutoConfigureMockMvc` sobre el contexto completo frente al modo *standalone*: probar que las piezas están conectadas.
6. `@MockitoBean` para sustituir un bean externo dentro del contexto, sembrando datos en vez de romper el encapsulamiento de `TmdbMovieResult`.
7. Caché de contextos de Spring y una clase base común: un contenedor y un contexto para toda la suite.
8. Aislar datos entre tests con nombres únicos (`AtomicInteger`) en vez de limpiar, y por qué `@Transactional` no sirve aquí; `JsonPath.read` para encadenar peticiones.
9. Test de concurrencia real: una transacción por hilo, `Future.get()` para no perder excepciones, y un control que pasó de 4/40 a 40/40 colisiones.
