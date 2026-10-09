# Fase 12 — Teoría: límite de intentos de login

Este documento recoge los conceptos que aparecen por primera vez en la Fase 12 (límite de intentos de login fallidos), comparando el código de la Fase 12 (commit `463ef42`) contra el de la Fase 11 (`d98b806`).

No se repiten aquí:
- la jerarquía `ApiException` y cómo elige Spring el `@ExceptionHandler` (Fases 1 y 8);
- las cabeceras obligatorias de algunos errores, como `WWW-Authenticate` o `Allow` (Fase 8);
- la conversión de `"15m"` a `Duration` (Fase 9);
- `X-Forwarded-For` y `forward-headers-strategy` (Fase 9);
- `ExecutorService`/`CountDownLatch` en tests (Fases 7 y 10);
- el experimento de control.

El patrón "comprobar y actuar" se explicó en la Fase 7 para la base de datos; aquí reaparece **en memoria**, y solo se explica lo que cambia.

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. Fuerza bruta, *password spraying* y limitar por email **y** por IP

**Qué es.** Hay dos ataques típicos contra un login:
- **Fuerza bruta.** Muchas contraseñas contra **una** cuenta.
- ***Password spraying*.** Unas pocas contraseñas muy comunes (`123456`, `password`...) contra **muchas** cuentas. Así se evita disparar el bloqueo de cada cuenta individual.

Limitar los intentos (*rate limiting*) no impide adivinar, pero hace que adivinar sea **lentísimo**.

**Para qué sirve.** Sin límite, un script puede probar miles de contraseñas por minuto. Con 5 fallos cada 15 minutos por cuenta, un atacante se queda en unos 480 intentos al día por cuenta.

**Por qué se ha usado en este proyecto (y las decisiones que tomaste).** La demo será pública en Internet. Elegiste:
- **Límite propio, en memoria.** Sin dependencias nuevas, se entiende entero, y basta con una sola instancia de la aplicación.
- **Por email y por IP.**
  - El contador por **email** frena la fuerza bruta contra una cuenta aunque el atacante cambie de IP.
  - El contador por **IP** frena el *password spraying*, en el que cada cuenta recibe pocos intentos y el contador por email no saltaría nunca.
- **Límites:** 5 fallos por email y 20 por IP cada 15 minutos.

**Cómo funciona conceptualmente, y sus límites conocidos.** Cada clave (un email o una IP) tiene su propio contador. Basta con que **uno** de los dos esté agotado para responder 429. Tres limitaciones aceptadas:
- **Bloqueo malintencionado.** Alguien puede bloquear el login de otra persona fallando a propósito con su email. Por eso la ventana es corta: el daño dura como mucho 15 minutos.
- **Botnets.** Un atacante con muchas IPs esquiva el contador por IP, pero no el de email.
- **Estado en memoria.** Se pierde al reiniciar la aplicación y no se compartiría entre varias instancias. Con varias instancias haría falta un almacén común, como Redis.

**Ejemplo aislado:**

```
Fuerza bruta:       ana@x.com + {pass1, pass2, pass3, ...}     -> lo frena el contador por EMAIL
Password spraying:  {ana, beto, carla, ...}@x.com + "123456"   -> lo frena el contador por IP
```

**Ejemplo en el proyecto** ([`application.yml`](src/main/resources/application.yml)): los límites son configurables, sin tocar código:

```yaml
app:
  login-limit:
    max-failures-per-email: 5
    max-failures-per-ip: 20
    window: 15m
    purge-interval: 5m
```

---

## 2. `429 Too Many Requests` y la cabecera `Retry-After`

**Qué es.** `429` es el código HTTP para "has hecho demasiadas peticiones". `Retry-After` es la cabecera que indica **cuántos segundos** esperar antes de volver a intentarlo.

**Para qué sirve.** Un cliente bien hecho, como el futuro frontend, puede mostrar "vuelve a intentarlo en 12 minutos" o reintentar solo, sin adivinar cuánto esperar.

**Por qué se ha usado en este proyecto.** Es la respuesta estándar para un límite de frecuencia. Distingue el bloqueo de un simple "contraseña incorrecta" (`401 INVALID_CREDENTIALS`). El cuerpo mantiene el formato de la Sección 10, con el código `TOO_MANY_LOGIN_ATTEMPTS`.

**Cómo funciona conceptualmente.** Se calcula cuánto falta para que caduque la ventana que provoca el bloqueo, **redondeando hacia arriba**, para no invitar nunca a reintentar un segundo antes de tiempo. Medido: justo tras el quinto fallo, `Retry-After: 900` (15 minutos); diez minutos después, `300`.

**Ejemplo aislado:**

```http
HTTP/1.1 429 Too Many Requests
Retry-After: 120
Content-Type: application/json

{"error":"RATE_LIMITED","message":"Prueba otra vez en 2 minutos."}
```

**Ejemplo en el proyecto** (respuesta real medida con curl):

```
HTTP/1.1 429
Retry-After: 900
{"timestamp":"...","status":429,"error":"TOO_MANY_LOGIN_ATTEMPTS",
 "message":"Demasiados intentos de inicio de sesión fallidos. Vuelve a intentarlo en 900 segundos.","path":"/api/auth/login"}
```

---

## 3. El algoritmo: una ventana fija que empieza con el primer intento

**Qué es.** Hay varios algoritmos clásicos de *rate limiting*:

| Algoritmo | Idea | A favor | En contra |
|---|---|---|---|
| **Ventana fija** (el nuestro) | Un contador que vuelve a cero cuando termina la ventana | Muy simple: un instante de inicio y un número | Admite pequeñas "ráfagas" justo al cambiar de ventana |
| Ventana deslizante | Cuenta los intentos de los últimos N minutos exactos | Más precisa | Guarda la hora de cada intento: más memoria |
| *Token bucket* (Bucket4j) | Un cubo de "fichas" que se rellena a ritmo constante | Ideal para limitar **todo** el tráfico | No encaja con "contar solo fallos" |

**Para qué sirve conocerlos.** Para elegir según lo que se quiere medir. Aquí no se limita el tráfico en general, sino **los fallos de login**.

**Por qué se ha usado en este proyecto.** La ventana empieza con el **primer intento** de cada clave, no en momentos fijos del reloj como "cada cuarto de hora". Así un atacante no puede esperar al cambio de cuarto para concentrar sus intentos. Para un login, la imprecisión de la ventana fija no importa: 5 fallos frente a 5 y pico no cambian la protección.

**Cómo funciona conceptualmente.** Cada clave guarda un `record Window(Instant start, int attempts)`:
- Si no hay ventana o ya caducó, el intento abre una nueva con `attempts = 1`.
- Si está vigente y no ha llegado al máximo, suma 1.
- Si ha llegado al máximo, responde 429 con el tiempo que falta.

**Ejemplo aislado:**

```java
record Ventana(Instant inicio, int intentos) {}

boolean caducada(Ventana v, Instant ahora, Duration duracion) {
    return !ahora.isBefore(v.inicio().plus(duracion));
}
```

**Ejemplo en el proyecto** ([`LoginAttemptLimiter.java`](src/main/java/com/sharebox/sharebox_api/modules/auth/LoginAttemptLimiter.java)):

```java
private record Window(Instant start, int attempts) {
}

private boolean isExpired(Window w, Instant now) {
    return !now.isBefore(w.start().plus(window));
}
```

---

## 4. Decisiones de seguridad que no se ven a simple vista

**Qué es.** Un limitador ingenuo puede tener agujeros que un atacante aprovecharía. Hay cinco decisiones, cada una contra un ataque concreto:

| Decisión | Ataque que evita |
|---|---|
| **Con el límite agotado se responde 429 sin mirar la contraseña**, aunque sea correcta | Si la correcta respondiera distinto (200 o un error diferente), el atacante sabría que ha acertado, aunque no pudiera entrar todavía |
| **Un login correcto reinicia el contador del email** | Ninguno: quien acierta la contraseña es el dueño de la cuenta, y un despiste anterior no debe penalizarle |
| **A la IP solo se le devuelve la reserva de *ese* intento**, sin reiniciarla | Un atacante podría intercalar logins correctos en **su propia** cuenta para "limpiar" su IP y seguir probando contra otras |
| **Si la IP está bloqueada no se gasta cupo del email, y viceversa** | Que los intentos rechazados agoten cupos ajenos y bloqueen a terceros |
| **El email se normaliza** (`Ana@X.com` = `ana@x.com`) | Variar mayúsculas para tener 5 intentos "nuevos" por cada variante |

**Para qué sirve.** Un control de seguridad solo vale si no se puede esquivar fácilmente.

**Por qué se ha usado en este proyecto.** Cada decisión tiene su test:
- `login_conLimiteAgotado_lanza429SinBuscarUsuarioNiComprobarPassword` verifica que, bloqueado, **no se llama** ni al repositorio ni al `PasswordEncoder`;
- `unLoginCorrectoSoloDevuelveSuPropiaReservaDeIp_noLimpiaLosFallosAnteriores`;
- `siLaIpEstaBloqueada_elIntentoNoGastaElCupoDelEmail`;
- `elEmailNoDistingueMayusculas`.

**Cómo funciona conceptualmente.** En la verificación en vivo se vieron dos de estas decisiones actuando:
- El séptimo intento, con la contraseña **correcta**, recibió 429.
- En local, el bloqueo por IP llegó en el intento **16** y no en el 21, y es lo esperado: la IP ya llevaba 5 fallos de la prueba anterior, y los dos intentos rechazados por email no le habían gastado cupo (5 + 15 = 20).

**Ejemplo aislado:**

```java
// MAL: delata el acierto aunque el usuario esté bloqueado
if (passwordCorrecta && bloqueado) throw new TooManyAttempts();   // 429 solo si acierta...
if (!passwordCorrecta) throw new InvalidCredentials();            // ...y 401 si falla

// BIEN: el bloqueo se decide antes y no depende de la contraseña
limitador.comprobar(email, ip);   // 429 igual para todos
```

**Ejemplo en el proyecto** ([`AuthService.java`](src/main/java/com/sharebox/sharebox_api/modules/auth/AuthService.java)):

```java
public AuthResponseDto login(LoginRequest request, String clientIp) {
    loginAttemptLimiter.acquire(request.email(), clientIp);   // primero el límite

    User user = userRepository.findByEmail(request.email())
            .orElseThrow(InvalidCredentialsException::new);
    if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
        throw new InvalidCredentialsException();
    }

    loginAttemptLimiter.onSuccess(request.email(), clientIp); // devolver la reserva
    return new AuthResponseDto(jwtService.generateToken(user.getId()));
}
```

---

## 5. Cabeceras propias en una excepción de dominio, sin romper la dirección de las dependencias

**Qué es.** Hay dos ideas:
- Una clase base puede ofrecer un método con comportamiento **por defecto** que las subclases **sobrescriben** (`@Override`) para aportar lo suyo.
- En una arquitectura por capas o módulos, las dependencias deben ir **en un solo sentido**. Aquí, los módulos (`modules/*`) dependen de lo compartido (`shared/*`), nunca al revés.

**Para qué sirve.** La primera permite extender un mecanismo común sin llenarlo de casos especiales. La segunda evita que `shared` acabe conociendo a todos los módulos y que cualquier cambio en uno obligue a tocar la base.

**Por qué se ha usado en este proyecto.** El 429 necesita la cabecera `Retry-After`, y el manejador de `ApiException` no ponía cabeceras. La primera versión que escribí añadía al `GlobalExceptionHandler` (en `shared/web`) un manejador específico para `TooManyLoginAttemptsException`, que vive en `modules/auth`. Funcionaba, pero hacía que **`shared` importara un módulo**. Lo corregí antes de seguir:
- `ApiException` tiene ahora un método `getHeaders()`, vacío por defecto.
- `TooManyLoginAttemptsException` lo sobrescribe para añadir `Retry-After`.
- El manejador común de `ApiException` añade las cabeceras que reciba, sin saber de qué excepción se trata.

**Cómo funciona conceptualmente.** Es **polimorfismo**: el manejador llama a `ex.getHeaders()` sobre un `ApiException`, y Java ejecuta la versión de la subclase real. Cualquier excepción futura que necesite cabeceras solo tiene que sobrescribir ese método, sin tocar `shared`.

**Ejemplo aislado:**

```java
abstract class Notificacion {
    String asunto() { return "Aviso"; }               // por defecto
}
class AvisoDePago extends Notificacion {
    @Override String asunto() { return "Pago pendiente"; }
}
```

**Ejemplo en el proyecto** ([`ApiException.java`](src/main/java/com/sharebox/sharebox_api/shared/web/ApiException.java), [`TooManyLoginAttemptsException.java`](src/main/java/com/sharebox/sharebox_api/modules/auth/TooManyLoginAttemptsException.java) y [`GlobalExceptionHandler.java`](src/main/java/com/sharebox/sharebox_api/shared/web/GlobalExceptionHandler.java)):

```java
// shared/web/ApiException.java
public HttpHeaders getHeaders() {
    return new HttpHeaders();
}

// modules/auth/TooManyLoginAttemptsException.java
@Override
public HttpHeaders getHeaders() {
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
    return headers;
}

// shared/web/GlobalExceptionHandler.java
return ResponseEntity.status(ex.getStatus()).headers(ex.getHeaders()).body(body);
```

---

## 6. La IP del cliente: `getRemoteAddr()`, el proxy y los tests

**Qué es.** `HttpServletRequest.getRemoteAddr()` devuelve la IP desde la que llegó la conexión. En la Fase 9 vimos que, detrás de un proxy, esa sería la IP del proxy, y que con `forward-headers-strategy` Spring la sustituye por la de `X-Forwarded-For`.

**Para qué sirve.** Para que el contador por IP cuente **clientes**, no proxies.

**Por qué se ha usado en este proyecto.** El controller obtiene la IP y se la pasa al servicio. La prueba en vivo confirmó la configuración de la Fase 9: 21 logins fallidos con emails distintos, cada uno con un `X-Forwarded-For` diferente:

| Perfil | ¿Se respeta `X-Forwarded-For`? | Resultado |
|---|---|---|
| Local (sin proxy) | No: todo cuenta como `127.0.0.1` | 429 a partir del intento 16 |
| `prod` (detrás de proxy) | Sí: 21 IPs distintas | Ningún 429 por IP |

Esto ilustra la advertencia de la Fase 9. Con el perfil `prod` **sin** un proxy delante que sobrescriba la cabecera, un atacante podría inventarse una IP distinta en cada intento y esquivar el contador por IP. El contador por email seguiría protegiendo cada cuenta. Por eso esa opción solo se activa en `prod`.

**Cómo funciona conceptualmente (en los tests).** El limitador es **un solo bean** compartido por todos los tests de integración (un único contexto desde la Fase 10), y MockMvc usa por defecto la IP `127.0.0.1`. Si todos los tests usaran esa IP, sus fallos se sumarían y un test podría recibir un 429 provocado por otro. Por eso cada test fija su propia IP con un `RequestPostProcessor`. Es la misma idea de "datos únicos por test" de la Fase 10, aplicada a un estado en memoria.

**Ejemplo aislado:**

```java
mockMvc.perform(get("/api/algo").with(req -> { req.setRemoteAddr("10.1.2.3"); return req; }));
```

**Ejemplo en el proyecto** ([`AuthController.java`](src/main/java/com/sharebox/sharebox_api/modules/auth/AuthController.java) y [`LoginRateLimitIntegrationTest.java`](src/test/java/com/sharebox/sharebox_api/integration/LoginRateLimitIntegrationTest.java)):

```java
@PostMapping("/login")
public AuthResponseDto login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
    return authService.login(request, httpRequest.getRemoteAddr());
}
```

```java
.with(request -> {
    request.setRemoteAddr(ip);
    return request;
});
```

---

## 7. Inyectar el tiempo: `Clock` y un reloj controlable en los tests

**Qué es.** El código que llama directamente a `Instant.now()` depende del reloj real, y probarlo exigiría **esperar** de verdad. Si en cambio recibe un `java.time.Clock` y le pide la hora (`clock.instant()`), el test puede darle un reloj **falso** que avanza cuando el test quiere.

**Para qué sirve.** Para probar en milisegundos lógica que depende del tiempo (caducidades, ventanas, plazos) y que el resultado sea siempre el mismo.

**Por qué se ha usado en este proyecto.** Sin esto, probar "tras 15 minutos se puede volver a intentar" haría que el test tardara 15 minutos. `MutableClock` es una subclase de `Clock` que solo avanza cuando el test llama a `advance(...)`. El test comprueba que `Retry-After` vale 900, avanza 10 minutos, comprueba 300, avanza 5 más y comprueba que vuelve a admitir intentos. Todo en 46 ms.

**Cómo funciona conceptualmente.** El limitador tiene **dos constructores**:
- **Uno público, con `@Autowired`:** el que usa Spring. Lee la configuración y crea `Clock.systemUTC()`.
- **Uno *package-private*:** recibe el `Clock`. Solo lo ven las clases del mismo paquete, como el test.

`@Autowired` le dice a Spring cuál de los dos usar cuando hay varios.

**Ejemplo aislado:**

```java
class Cupon {
    private final Clock clock;
    Cupon(Clock clock) { this.clock = clock; }
    boolean caducado(Instant hasta) { return clock.instant().isAfter(hasta); }
}

// test:
Clock fijo = Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC);
```

**Ejemplo en el proyecto** ([`LoginAttemptLimiter.java`](src/main/java/com/sharebox/sharebox_api/modules/auth/LoginAttemptLimiter.java) y [`LoginAttemptLimiterTest.java`](src/test/java/com/sharebox/sharebox_api/modules/auth/LoginAttemptLimiterTest.java)):

```java
@Autowired
public LoginAttemptLimiter(@Value("${app.login-limit.max-failures-per-email}") int maxPerEmail, ...) {
    this(maxPerEmail, maxPerIp, window, Clock.systemUTC());
}

/** Para los tests: un reloj controlable evita esperar minutos reales. */
LoginAttemptLimiter(int maxPerEmail, int maxPerIp, Duration window, Clock clock) { ... }
```

```java
static class MutableClock extends Clock {
    private Instant now = Instant.parse("2026-10-09T10:00:00Z");
    void advance(Duration duration) { now = now.plus(duration); }
    @Override public Instant instant() { return now; }
    // getZone() y withZone() completan la clase abstracta
}
```

---

## 8. Tareas periódicas con `@Scheduled`, y por qué hace falta limpiar la memoria

**Qué es.** `@Scheduled` marca un método para que Spring lo ejecute **periódicamente** en segundo plano (`fixedRate` = cada X tiempo). No funciona hasta que se activa la planificación con `@EnableScheduling`.

**Para qué sirve.** Para tareas de mantenimiento que no dependen de ninguna petición: limpiezas, recálculos, avisos...

**Por qué se ha usado en este proyecto.** Cada email o IP que falla un login deja una entrada en los mapas del limitador. Si nunca se borraran, un atacante que probara millones de emails distintos haría crecer la memoria **sin límite**, hasta tumbar la aplicación: un ataque de denegación de servicio por el propio mecanismo de defensa. Cada 5 minutos, `purgeExpired()` borra las ventanas caducadas, que ya no protegen nada.

**Cómo funciona conceptualmente.**
- **Intervalo configurable.** Se lee de una propiedad (`fixedRateString = "${app.login-limit.purge-interval}"`). Que el contexto arranque confirma que Spring acepta el formato `5m`; si no, la aplicación no arrancaría.
- **Activación.** `@EnableScheduling` se puso en la clase principal (`ShareboxApiApplication`), visible para cualquiera que lea el proyecto.
- **En los tests.** El test llama a `purgeExpired()` directamente con el reloj controlable, en lugar de esperar a que la ejecute el planificador.

**Ejemplo aislado:**

```java
@Scheduled(fixedRate = 60_000)   // cada minuto
public void borrarSesionesCaducadas() { ... }
```

**Ejemplo en el proyecto** ([`LoginAttemptLimiter.java`](src/main/java/com/sharebox/sharebox_api/modules/auth/LoginAttemptLimiter.java)):

```java
@Scheduled(fixedRateString = "${app.login-limit.purge-interval}")
public void purgeExpired() {
    Instant now = clock.instant();
    byEmail.values().removeIf(w -> isExpired(w, now));
    byIp.values().removeIf(w -> isExpired(w, now));
}
```

---

## 9. Atomicidad en memoria: `ConcurrentHashMap.compute` y "reservar y devolver"

**Qué es.** El "comprobar y actuar" de la Fase 7 también existe **en memoria**: varios hilos (peticiones simultáneas) leen un contador, deciden según lo leído y escriben. `ConcurrentHashMap.compute(clave, función)` ejecuta "leer el valor actual, calcular el nuevo y escribirlo" como **una sola operación atómica** para esa clave. Mientras un hilo está dentro, los demás que quieran modificar la misma clave esperan.

**Para qué sirve.** Para que un límite de seguridad aguante un ataque con peticiones simultáneas, que es exactamente lo que haría un script.

**Por qué se ha usado en este proyecto.** El enfoque intuitivo, "¿lleva menos de 5 fallos? → comprobar la contraseña → si falla, sumar 1", tiene dos problemas:
1. **Es un "comprobar y actuar":** 100 peticiones simultáneas pasarían la comprobación antes de que ninguna sumase.
2. **Lo que debe contar es un fallo**, y un fallo solo se conoce *después* de comprobar la contraseña.

La solución es **reservar y devolver**:
- **Reservar.** `acquire` suma el intento atómicamente (con `compute`) **antes** de comprobar la contraseña, o rechaza si el cupo está agotado.
- **Devolver.** Si el login acierta, `onSuccess` devuelve esa reserva.

El efecto neto es que solo cuentan los fallos, y sin carrera.

**Cómo funciona conceptualmente.** Hay dos detalles más:
- **`Window` es un `record`, inmutable.** `compute` no modifica la ventana existente: devuelve **una nueva** (`new Window(start, attempts + 1)`). Con objetos inmutables no hay estados a medio modificar que otro hilo pueda ver.
- **Un truco para sacar un dato de la lambda.** Dentro de `compute` solo se pueden usar variables "efectivamente finales". Para sacar los segundos de `Retry-After` se usa un array de un elemento (`long[] retryAfter`): la referencia al array no cambia, aunque cambie su contenido.

**Experimento de control.** Test: 100 hilos atacan el mismo email a la vez, cada uno desde una IP distinta, como una *botnet*, y deben pasar **exactamente 5**. Con `compute`, pasan 5. Sustituyendo temporalmente la reserva por la versión ingenua (`get` → comprobar → `put`), el test falló en **3 de 3** ejecuciones con **100 de 100** intentos admitidos: el límite **desaparece por completo**. Casi todos los hilos leen el contador vacío y escriben "1 intento" encima del de los demás. Es la **actualización perdida** de la Fase 5, aplicada ahora a un contador de seguridad. Después se restauró el archivo (idéntico, sin marcas).

**Ejemplo aislado:**

```java
Map<String, Integer> visitas = new ConcurrentHashMap<>();

// MAL: tres pasos separados; dos hilos pueden leer el mismo valor
Integer actual = visitas.get(pagina);
visitas.put(pagina, actual == null ? 1 : actual + 1);

// BIEN: una única operación atómica para esa clave
visitas.compute(pagina, (k, v) -> v == null ? 1 : v + 1);
```

**Ejemplo en el proyecto** ([`LoginAttemptLimiter.java`](src/main/java/com/sharebox/sharebox_api/modules/auth/LoginAttemptLimiter.java)):

```java
private long reserve(Map<String, Window> counters, String key, int max, Instant now) {
    long[] retryAfter = {0};
    counters.compute(key, (k, current) -> {
        if (current == null || isExpired(current, now)) {
            return new Window(now, 1);
        }
        if (current.attempts() >= max) {
            retryAfter[0] = secondsUntilExpiry(current, now);
            return current;
        }
        return new Window(current.start(), current.attempts() + 1);
    });
    return retryAfter[0];
}
```

---

## Resumen de conceptos nuevos

1. Fuerza bruta frente a *password spraying*, por qué limitar por email **y** por IP, y las limitaciones aceptadas (bloqueo malintencionado durante 15 min, estado en memoria de una sola instancia).
2. `429 Too Many Requests` con `Retry-After` redondeado hacia arriba.
3. Algoritmos de *rate limiting* (ventana fija, deslizante, *token bucket*) y por qué una ventana fija anclada al primer intento.
4. Cinco decisiones de seguridad del limitador: no delatar un acierto, reiniciar el email al acertar, no "lavar" la IP, no gastar cupos ajenos y normalizar el email.
5. Cabeceras propias en una excepción mediante un método sobrescribible (`getHeaders`), corrigiendo una dependencia de `shared` hacia un módulo.
6. La IP del cliente con `getRemoteAddr()`, verificada en vivo en local frente a `prod`, y una IP por test para aislar el estado compartido del limitador.
7. Inyectar el tiempo con `Clock`, un reloj controlable en los tests y un constructor *package-private* junto al de Spring (`@Autowired`).
8. Tareas periódicas con `@Scheduled`/`@EnableScheduling` para que la memoria del limitador no crezca sin límite.
9. Atomicidad en memoria con `ConcurrentHashMap.compute`, el patrón "reservar y devolver", `record` inmutables entre hilos, y un control que pasó de 5 a 100 intentos admitidos sin atomicidad.
