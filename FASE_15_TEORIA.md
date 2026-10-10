# Fase 15 — Teoría: despliegue online con datos de demo

Este documento recoge los conceptos que aparecen por primera vez en la Fase 15 (despliegue de la demo pública en Render + Neon), comparando el código de la Fase 15 (commits `a6bdde9`, `a45f3e1` y `6e31c54`) contra el de la Fase 14 (`dc4d650`).

No se repiten aquí:
- Docker, la imagen y `MaxRAMPercentage` (Fase 14);
- los perfiles de Spring y `X-Forwarded-For` (Fase 9);
- la CI (Fase 11);
- el límite de login (Fase 12);
- el experimento de control.

Igual que en las Fases 11 y 14, hay **dos partes**: el proceso seguido y los conceptos.

**Resultado:** la demo está en **https://sharebox-api.onrender.com** (Swagger UI en `/swagger-ui.html`), con usuario `demo@sharebox.app` y contraseña `sharebox-demo`.

---

# Parte A — El proceso, paso a paso

| # | Paso | Por qué |
|---|---|---|
| 1 | Pediste una plataforma **gratuita** para enseñar la app a amigos y profesores, con opción de pasar a pago si funciona | Es el requisito que guía todas las decisiones |
| 2 | Buscar en la web (modo exhaustivo) los planes gratuitos **vigentes**: Render, Koyeb, Fly.io, Railway, Cloud Run y Neon | Los planes gratuitos cambian a menudo; los datos de memoria no valen |
| 3 | Descartar Fly.io (sin plan gratuito), Railway (prueba de 30 días), la Postgres gratuita de Render (**se borra a los 30 días**) y Koyeb (altas restringidas, base de datos de 5 h al mes) | Con fuentes citadas |
| 4 | **Elegiste Render + Neon** y datos de demo con películas reales | Sin tarjeta, el `Dockerfile` sirve tal cual y Neon no caduca |
| 5 | Comprobar en la documentación de Render la sintaxis actual de `render.yaml` | Nombres de campo vigentes (`autoDeployTrigger: checksPass`) |
| 6 | Primer intento de simular el plan gratuito: **Docker Desktop estaba parado** | Se siguió con lo que no necesitaba Docker |
| 7 | Escribir `DemoDataSeeder`. Diseño: el usuario demo, cuyas credenciales son públicas, **no es admin** | Que ningún visitante pueda destruir la demo |
| 8 | **Hallazgo:** borrar un post no restaba sus estrellas del autor (fallo de las Fases 4-5). **Te pregunté** y elegiste arreglarlo con un evento | Rompía la invariante de la Fase 7 y era explotable en una demo pública |
| 9 | Test que reproduce el fallo (**rojo**: `expected 0 but was 9`), arreglo, test en verde; commit aparte `a6bdde9` | El orden correcto para arreglar un fallo |
| 10 | Simular el plan gratuito en local (`--cpus 0.1 --memory 512m`, Postgres temporal aparte): **196 s** de arranque, 292 MB | Medir antes de desplegar, sin ensuciar tu base de datos local |
| 11 | Probar `-XX:TieredStopAtLevel=1`: **105 s** y 242 MB. Probar además *lazy initialization*: 100 s (apenas mejora) → **descartada** | Una variable cada vez; no aceptar una mejora que rompe el *fail fast* |
| 12 | Commit `a45f3e1` (`render.yaml` + cargador de demo); push a `main` **con tu permiso** | Render lee `render.yaml` de `main` |
| 13 | Creaste las cuentas de Neon y Render e introdujiste los secretos en la web de Render | Ningún secreto pasa por un archivo |
| 14 | Primera verificación pública: casi todo bien, pero **0 posts y búsqueda → 500** | Incidente en producción |
| 15 | Diagnóstico sin acceso a los logs: la causa probable era `TMDB_API_KEY` mal puesta en Render | Hipótesis a partir de los síntomas |
| 16 | **Segundo hallazgo:** la idempotencia del cargador era demasiado gruesa y nunca habría reintentado los posts | Un fallo parcial quedaba para siempre |
| 17 | Cargador idempotente **paso a paso** y protegido para no bloquear el arranque, con test que reproduce el incidente y control; commit `6e31c54` | Que la demo se repare sola |
| 18 | Corregiste la key (la búsqueda pasó de **500 a 200**: hipótesis confirmada); push a `main` con tu permiso; un **vigilante** consultó la demo cada 30 s | Esperar sin preguntarte cada poco |
| 19 | A las 18:48 aparecieron los 5 posts; verificación completa de la demo pública | Cierre |

---

# Parte B — Los conceptos

## 1. Elegir una plataforma (PaaS) con datos, para un objetivo concreto

**Qué es.** Un **PaaS** (*Platform as a Service*) ejecuta tu aplicación sin que administres servidores: le das el código o la imagen y se encarga de construir, arrancar, dar HTTPS y reiniciar. Los planes gratuitos tienen límites que cambian a menudo: recursos, apagado por inactividad, caducidad de las bases de datos, tarjeta obligatoria...

**Para qué sirve elegir con método.** Una decisión mal informada se descubre tarde, por ejemplo el día que la base de datos se borra sola a los 30 días.

**Por qué se hizo así en este proyecto.** Tu requisito era concreto: **gratis ahora**, para amigos y profesores, y con un **camino fácil a un plan de pago** si gustaba. La búsqueda de octubre de 2026 dio:

| | Resultado |
|---|---|
| Fly.io | Sin plan gratuito para cuentas nuevas |
| Railway | Prueba de 5 $ durante 30 días, luego 5 $/mes |
| Postgres gratuita de Render | **Caduca a los 30 días** y después se borra |
| Koyeb | Altas restringidas tras su compra; base de datos gratuita de solo 5 h activas al mes |
| Google Cloud Run | Muy generoso, pero exige cuenta de facturación con tarjeta |
| **Render (web) + Neon (BD)** | **Elegida:** sin tarjeta, construye el `Dockerfile` y Neon no caduca |

**Cómo funciona conceptualmente.** El precio de lo gratuito es el **apagado por inactividad**: tras 15 minutos sin tráfico, Render para el contenedor, y el siguiente visitante espera a que arranque (*cold start*). Es aceptable para una demo si se avisa ("abre el enlace un par de minutos antes de enseñarlo"). Pasar a pago (un plan de Render desde ~7 $/mes sin apagado) no exige tocar el código.

**Ejemplo aislado:**

```
Criterios -> coste | tarjeta | recursos | ¿se duerme? | ¿la BD caduca? | facilidad | camino a pago
```

**Ejemplo en el proyecto:** la tabla comparativa con sus fuentes, en la conversación de esta fase.

---

## 2. Una base de datos gestionada y separada: Neon

**Qué es.** En lugar de ejecutar Postgres junto a la app, se usa un servicio que lo gestiona: copias, actualizaciones y disponibilidad. **Neon** es un Postgres "*serverless*": su parte de cómputo **se suspende sola** a los 5 minutos sin uso y despierta con la siguiente consulta. El plan gratuito ofrece 1 GB y 100 horas de cómputo al mes.

**Para qué sirve.** Separa el ciclo de vida de los **datos** del de la **aplicación**. Render puede reconstruir y reiniciar la app cuantas veces quiera (en cada despliegue o cada vez que se duerme), y los datos siguen intactos en Neon.

**Por qué se ha usado en este proyecto.**
- **Neon no caduca**, a diferencia de la Postgres gratuita de Render.
- **Su suspensión encaja con la de Render.** Cuando la app se duerme se cierran sus conexiones y Neon puede suspenderse también, así que no se gastan horas de cómputo mientras nadie usa la demo.
- **Mismas condiciones que en local.** Se creó en **Frankfurt**, como la app, para que estén cerca, y con **Postgres 16**, la misma versión que en local y en los tests.

**Cómo funciona conceptualmente.** La conexión que pide la app tiene dos detalles:
- **`?sslmode=require`:** el tráfico entre Render y Neon va por Internet, así que debe ir cifrado.
- **Conexión directa, sin el *pooling* de Neon.** Ese *pooling* (PgBouncer en modo transacción) puede dar problemas con Flyway y con la forma en que Hibernate reutiliza las consultas preparadas. La app ya tiene su propio pool (HikariCP).

**Ejemplo aislado:**

```
DB_URL=jdbc:postgresql://ep-xxxx.eu-central-1.aws.neon.tech/neondb?sslmode=require
```

**Ejemplo en el proyecto:** las variables `DB_URL`, `DB_USERNAME` y `DB_PASSWORD` del perfil `prod` (Fase 9), cuyo valor solo existe en la configuración de Render.

---

## 3. Infraestructura como código: el *Blueprint* `render.yaml` y los secretos

**Qué es.** Describir la infraestructura (qué servicio, qué plan, qué región, qué variables) en un **archivo versionado**, en lugar de configurarla a mano en una web.

**Para qué sirve.**
- **Es reproducible:** se puede volver a crear igual.
- **Es revisable:** los cambios pasan por Git como el código.
- **Documenta solo:** cualquiera ve cómo está desplegado.

**Por qué se ha usado en este proyecto.** El `render.yaml` define:
- un servicio Docker en plan `free`, región `frankfurt`;
- la comprobación de salud en `/api/health`;
- los perfiles `prod,demo`.

Los **secretos no están en el archivo**:
- **`JWT_SECRET: generateValue: true`:** Render genera un valor aleatorio de 256 bits (32 bytes, justo lo que exige `JwtService`). Nadie lo conoce, ni siquiera tú.
- **`sync: false`** (conexión a Neon y API key de TMDb): Render pide el valor en su web al crear el servicio y lo guarda él.

**Cómo funciona conceptualmente.** Antes de usarlo se consultó la especificación oficial, para escribir los campos vigentes (`autoDeployTrigger` sustituye al antiguo `autoDeploy`). Después se validó que era YAML correcto. En el incidente del paso 14, `TMDB_API_KEY` no había quedado bien: los valores `sync: false` dependen de que alguien los introduzca correctamente en la web, y el archivo no puede comprobarlo.

**Ejemplo aislado:**

```yaml
services:
  - type: web
    runtime: docker
    envVars:
      - key: API_TOKEN
        sync: false       # se introduce en la web, no en Git
```

**Ejemplo en el proyecto** ([`render.yaml`](render.yaml)):

```yaml
- key: JWT_SECRET
  generateValue: true
- key: TMDB_API_KEY
  sync: false
```

---

## 4. Despliegue continuo condicionado a la CI (`autoDeployTrigger: checksPass`)

**Qué es.** **Despliegue continuo** (CD): cada commit en la rama principal se despliega automáticamente. **Condicionado a la CI**: solo si los tests de ese commit han pasado.

**Para qué sirve.** Un commit que rompe los tests **nunca** llega a la demo pública. Es la pieza que completa el ciclo CI/CD.

**Por qué se ha usado en este proyecto.** Se unen dos fases anteriores:
- **la CI de la Fase 11 decide**;
- **la imagen de la Fase 14 se despliega**.

Como vimos en la Fase 14, la imagen no ejecuta los tests porque ya los ha ejecutado la CI. Se vio en acción durante esta fase. Tras el push del arreglo del cargador, Render no desplegó en el momento: esperó a que GitHub Actions pasara sobre `main`, construyó la imagen, la arrancó, y los posts aparecieron.

**Cómo funciona conceptualmente.**

```
push a main -> GitHub Actions (CI) -> ¿verde? -> Render construye el Dockerfile -> arranca -> /api/health OK -> "Live"
                                   -> ¿rojo?  -> no se despliega; la versión anterior sigue en línea
```

**Ejemplo aislado:** `autoDeployTrigger: commit` desplegaría aunque la CI fallase; `off` obliga a desplegar a mano.

**Ejemplo en el proyecto:** `autoDeployTrigger: checksPass` en `render.yaml`.

---

## 5. Simular el entorno de producción en local antes de desplegar

**Qué es.** Reproducir en tu máquina las **limitaciones** del entorno real para medir cómo se comporta la app allí.

**Para qué sirve.** Para descubrir los problemas antes que los usuarios, y con todas las herramientas de diagnóstico a mano.

**Por qué se ha usado en este proyecto.** El plan gratuito de Render da **0,1 CPU y 512 MB**, muy poco para una aplicación Spring Boot. Docker permite imponer esos mismos límites a un contenedor (`--cpus 0.1 --memory 512m`). La simulación usó:
- **Un Postgres temporal y una red Docker propia**, para no ensuciar tu base de datos local con los datos de demo, y borrados al terminar.
- **Una base de datos vacía en cada medición**, para comparar en igualdad de condiciones.
- **La API key de TMDb solo como variable del proceso.**

El resultado fue la gran sorpresa de la fase: **196 segundos de arranque**. Desplegar sin medirlo habría dejado a cada visitante esperando más de 3 minutos tras cada periodo de inactividad.

**Cómo funciona conceptualmente.** `--cpus 0.1` no hace la CPU más lenta: limita el **tiempo** de CPU que el contenedor puede usar (10 ms de cada 100 ms). `--memory` fija un límite que, si se supera, hace que el sistema mate el proceso. La simulación es una aproximación: la CPU de Render no es la de tu portátil, pero el orden de magnitud y la comparación entre opciones sí son fiables.

**Ejemplo aislado:**

```bash
docker run --cpus 0.5 --memory 256m mi-imagen   # ¿cómo se comporta con la mitad de una CPU y 256 MB?
```

**Ejemplo en el proyecto** (resultados medidos):

| Configuración | Arranque de Spring | Memoria |
|---|---|---|
| Por defecto | 196 s | 292 MB |
| `-XX:TieredStopAtLevel=1` | **105 s** | **242 MB** |
| + *lazy initialization* | 100 s | 248 MB |

---

## 6. El compilador JIT de la JVM, y por qué con 0,1 CPU conviene limitarlo

**Qué es.** La JVM empieza **interpretando** el *bytecode* y va compilando a código máquina los métodos más usados (**JIT**, *just-in-time*). Tiene dos compiladores:
- **C1:** rápido de compilar; genera código razonable.
- **C2:** muy optimizador, pero gasta mucha CPU compilando.

Por defecto usa los dos en escalones (*tiered compilation*). Con **`-XX:TieredStopAtLevel=1`** se queda solo con C1.

**Para qué sirve.** En una aplicación que corre durante horas con CPU abundante, C2 compensa: el código final es más rápido. Con **una décima de CPU**, el trabajo de C2 compite con el propio arranque y lo frena.

**Por qué se ha usado en este proyecto.** Medido: el arranque bajó de 196 a 105 s y la memoria de 292 a 242 MB, porque C2 también ocupa memoria. Se pone en **`render.yaml`** (variable `JAVA_TOOL_OPTIONS`) y **no en el `Dockerfile`**, porque es un ajuste para ese entorno concreto. En local, en la CI o en un futuro plan de pago con más CPU, conviene la JVM completa.

**Por qué se descartó la *lazy initialization*.** Hace que Spring cree cada componente la primera vez que se usa, en lugar de al arrancar.
- **Apenas mejoró** (105 → 100 s), porque el cargador de demo usa casi todos los componentes nada más arrancar.
- **Tiene un coste serio: rompe el *fail fast*.** Errores como un `JWT_SECRET` inválido dejarían de parar el arranque y aparecerían con la primera petición de un visitante.

Una mejora del 5 % no justifica perder esa garantía.

**Cómo funciona conceptualmente.** `JAVA_TOOL_OPTIONS` es una variable de entorno que la JVM lee al arrancar y cuyas opciones se añaden a las de la línea de comandos. Permite ajustar la JVM desde la configuración de la plataforma, sin reconstruir la imagen.

**Ejemplo aislado:**

```bash
JAVA_TOOL_OPTIONS="-XX:TieredStopAtLevel=1" java -jar app.jar
# la JVM imprime: Picked up JAVA_TOOL_OPTIONS: -XX:TieredStopAtLevel=1
```

**Ejemplo en el proyecto** ([`render.yaml`](render.yaml)):

```yaml
- key: JAVA_TOOL_OPTIONS
  value: -XX:TieredStopAtLevel=1
```

---

## 7. Datos de demo: `ApplicationRunner` con `@Profile`, a través de los servicios reales

**Qué es.**
- **`ApplicationRunner`:** un componente cuyo método `run` ejecuta Spring **una vez que la aplicación ha arrancado**.
- **`@Profile("demo")` sobre una clase:** ese componente **solo existe** cuando el perfil `demo` está activo. En la Fase 9 los perfiles se usaron para la configuración (`application-prod.yml`); aquí activan o desactivan **código**.

**Para qué sirve.** Para cargar datos de ejemplo solo en el entorno de demo, nunca en local ni en los tests.

**Por qué se ha usado así en este proyecto.** Tres decisiones:
- **No como migración Flyway.** Las migraciones son el esquema real y se aplican en **todos** los entornos; mezclar en ellas datos de ejemplo los metería también en producción.
- **A través de los servicios reales** (`AuthService`, `GroupService`, `PostService`, `RatingService`), sin SQL directo. Así las medias, los contadores y el ranking salen de la misma lógica que en uso normal, y son coherentes por construcción. Verificado: ranking ana 21, beto 14, demo 12, carla 7, exactamente el diseñado.
- **Mínimo privilegio para unas credenciales públicas.** `demo@sharebox.app` / `sharebox-demo` irán en el README, así que cualquiera puede entrar con ellas. Por eso el usuario demo es **MEMBER**: puede publicar y puntuar, pero **no** borrar el grupo ni expulsar a nadie (verificado en la demo: 403 `INSUFFICIENT_ROLE`). El grupo pertenece a carla, cuya contraseña, como las de ana y beto, es aleatoria y no se publica.

**Cómo funciona conceptualmente.** El test no activa el perfil `demo`, porque eso crearía otro contexto de Spring y otro contenedor (Fase 10). Construye el cargador a mano con los componentes del contexto compartido y llama a `seed()`.

**Ejemplo aislado:**

```java
@Component
@Profile("dev")
class DatosDePrueba implements ApplicationRunner {
    public void run(ApplicationArguments args) { ... }   // solo con SPRING_PROFILES_ACTIVE=dev
}
```

**Ejemplo en el proyecto** ([`DemoDataSeeder.java`](src/main/java/com/sharebox/sharebox_api/demo/DemoDataSeeder.java)):

```java
@Component
@Profile("demo")
public class DemoDataSeeder implements ApplicationRunner { ... }
```

---

## 8. Idempotencia paso a paso, fallos parciales y no bloquear el arranque

**Qué es.**
- **Idempotente:** ejecutarlo una o diez veces deja el mismo resultado.
- **Idempotencia "gruesa":** "si ya existe X, no hagas nada".
- **Idempotencia paso a paso:** cada elemento comprueba si existe y solo se crea lo que falta.

**Para qué sirve la diferencia.** Con la gruesa, si la primera ejecución falla **a medias**, el estado incompleto se queda **para siempre**: X existe, así que nunca se reintenta lo demás.

**Por qué es relevante en este proyecto: el incidente.** La primera versión del cargador comprobaba solo si existía el usuario demo. En Render, TMDb falló (la key estaba mal), así que se crearon usuarios y grupo pero **0 posts**. Con esa lógica, **ningún arranque posterior habría creado los posts**, aunque se arreglara la key. La versión nueva:
- **busca o crea** cada usuario por email, el grupo por nombre y cada post por película y autor;
- **ignora** el 409 si alguien ya es miembro;
- **registra** cuántos posts se crean, cuántos ya existían y cuántos fallan.

El test reproduce exactamente el incidente, y el log muestra la secuencia:

```
Datos de demo: 4 posts creados ahora, 0 ya existían, 1 fallidos.
Datos de demo: 0 posts creados ahora, 4 ya existían, 1 fallidos.
Datos de demo: 1 posts creados ahora, 4 ya existían, 0 fallidos.
```

Con la idempotencia antigua, el test falla (`expected: 5 but was: 4`): es el experimento de control. Hay además un efecto útil: si un visitante borra un post de demo, el siguiente arranque (que en el plan gratuito ocurre a menudo) **lo repone**.

**No bloquear el arranque.** Si un `ApplicationRunner` lanza una excepción, **Spring detiene la aplicación**. La demo es secundaria y la API es lo principal. Por eso `run()` captura cualquier fallo del cargador, lo registra en el log y deja que la API arranque.

**Ejemplo aislado:**

```java
// Gruesa: un fallo a mitad deja el estado incompleto para siempre
if (existeElAdmin()) return;
crearAdmin(); crearCatalogo();          // si crearCatalogo() falla, nunca se reintenta

// Paso a paso: cada arranque completa lo que falte
if (!existeElAdmin()) crearAdmin();
for (Producto p : CATALOGO) if (!existe(p)) crear(p);
```

**Ejemplo en el proyecto** ([`DemoDataSeeder.java`](src/main/java/com/sharebox/sharebox_api/demo/DemoDataSeeder.java)):

```java
@Override
public void run(ApplicationArguments args) {
    try {
        seed();
    } catch (RuntimeException ex) {
        log.error("No se pudieron crear los datos de demo; la API arranca igualmente.", ex);
    }
}
```

---

## 9. Eventos de aplicación de Spring para desacoplar módulos (y el fallo que arreglaron)

**Qué es.** Un módulo **publica** un evento (`ApplicationEventPublisher.publishEvent(...)`) sin saber quién lo escucha. Otros módulos lo **reciben** con un método anotado con `@EventListener`. Por defecto, la entrega es **síncrona**: el receptor se ejecuta en el mismo hilo y **dentro de la misma transacción** que quien publica.

**Para qué sirve.** Permite que un módulo provoque reacciones en otros **sin depender de ellos**, y así evitar dependencias circulares.

**Por qué se ha usado en este proyecto.** El fallo: al borrar un post, Postgres borraba sus puntuaciones en cascada, pero el `total_score` del autor **no bajaba**, y el ranking seguía contando estrellas de un post que ya no existía. Arreglarlo exigía que, al borrar un post, alguien sumara sus estrellas y se las restara al autor. Pero el módulo `posts` no puede llamar a `ratings`, porque `ratings` ya depende de `posts` y se formaría un ciclo.

Con un evento:
- **`PostService.delete` publica `PostDeletingEvent` *antes* de borrar**, cuando las puntuaciones aún existen.
- **`RatingService.onPostDeleting` lo recibe**, suma las estrellas del post (con una consulta nueva, `sumStarsByPostId`) y se las resta al autor.
- **Al ser síncrono y en la misma transacción**, si el borrado falla, la resta también se deshace.

**El orden correcto para arreglar un fallo:**
1. **Un test que lo reproduce y falla:** `expected: 0 but was: 9`.
2. **El arreglo.**
3. **El mismo test, ahora en verde.**

Así se sabe que el test detecta el fallo y que el arreglo lo resuelve. Se hizo en un **commit aparte** (`a6bdde9`), para que el historial lo muestre como un cambio independiente del despliegue.

**Cómo funciona conceptualmente.** El evento es un simple `record` con lo que el receptor necesita: el id del post, el del grupo y el del autor. Un test unitario verifica con `InOrder` (Fase 7) que se publica **antes** del borrado, y otro que, sin permiso para borrar, no se publica nada.

**Ejemplo aislado:**

```java
// módulo pedidos (no conoce a facturación)
eventPublisher.publishEvent(new PedidoCanceladoEvent(pedidoId));

// módulo facturación
@EventListener
void onPedidoCancelado(PedidoCanceladoEvent e) { anularFactura(e.pedidoId()); }
```

**Ejemplo en el proyecto** ([`PostService.java`](src/main/java/com/sharebox/sharebox_api/modules/posts/PostService.java) y [`RatingService.java`](src/main/java/com/sharebox/sharebox_api/modules/ratings/RatingService.java)):

```java
// ANTES de borrar: sus ratings aún existen (después los borra ON DELETE CASCADE)
eventPublisher.publishEvent(new PostDeletingEvent(post.getId(), groupId, post.getAuthor().getId()));
postRepository.delete(post);
```

```java
@EventListener
@Transactional
public void onPostDeleting(PostDeletingEvent event) {
    long stars = ratingRepository.sumStarsByPostId(event.postId());
    if (stars == 0) {
        return;
    }
    GroupMember authorMembership = groupMemberService.getMembershipOrThrow(event.groupId(), event.authorId());
    authorMembership.addToScore((int) -stars);
}
```

---

## 10. Diagnosticar un fallo en producción sin ver los logs

**Qué es.** Cuando algo falla en un entorno al que no tienes acceso directo, se razona a partir de los **síntomas**, se formula una **hipótesis** y se busca una prueba que la **confirme o la descarte**.

**Para qué sirve.** Para no cambiar cosas a ciegas.

**Por qué se hizo así en este proyecto.** La primera verificación pública dio:

| Síntoma | Qué indicaba |
|---|---|
| Login, grupo, 4 miembros: OK | La app arrancó y Neon funciona |
| 0 posts | El cargador falló justo al publicar |
| `/api/movies/search` → **500** | Todo lo que depende de TMDb falla |
| La misma imagen con tu key, en local: 5 de 5 posts | El código no es el problema; algo del entorno de Render |
| TMDb sin key responde **401** | Y la app traduce cualquier fallo de TMDb distinto de 404 en un 500 |

**Hipótesis:** `TMDB_API_KEY` mal configurada en Render. Se dieron dos pistas para revisarla:
- **El formato del valor:** sin espacios, sin comillas y sin el nombre delante.
- **Que sea la credencial correcta.** TMDb ofrece dos: la **API Key** (32 caracteres hexadecimales), que es la que usa nuestra app como parámetro `api_key`, y el **API Read Access Token** (un texto largo que empieza por `eyJ`), que con nuestra app daría 401.

**Confirmación:** al corregir la key, el vigilante vio la búsqueda pasar de **500 a 200** a las 18:46. Hipótesis confirmada.

**Cómo funciona conceptualmente, y el vigilante.** Hacía falta esperar a que la CI pasara, Render construyera la imagen y la app arrancara. En vez de preguntarte cada poco, un script en segundo plano consultó la demo cada 30 segundos, con un límite de 25 minutos. Registraba el número de posts y el código de la búsqueda, y avisó en cuanto aparecieron los posts (18:48). Su registro sirvió además como evidencia de la secuencia:

```
18:45:18 posts=0 busqueda=500     <- key aún mal
18:46:26 posts=0 busqueda=200     <- key corregida (reinicio por cambio de variable)
18:48:34 posts=5 busqueda=200     <- desplegada la versión nueva del cargador
```

**Ejemplo aislado:**

```bash
until curl -s https://mi-app/health | grep -q ok; do sleep 30; done; echo "ya responde"
```

**Ejemplo en el proyecto:** la tabla y el registro de arriba.

---

## 11. Verificar una demo pública

**Qué es.** Comprobar, contra la URL real, que todo lo que funciona en local funciona también desplegado: datos, seguridad, errores, HTTPS y documentación.

**Para qué sirve.** El entorno real añade piezas que no existen en local: el proxy de la plataforma, HTTPS, otra base de datos y otra configuración.

**Por qué se ha hecho en este proyecto.** Verificación final de https://sharebox-api.onrender.com:

| Comprobación | Resultado |
|---|---|
| `http://` | **301** a `https://` (lo hace el proxy de Render) |
| Swagger UI / especificación | 200; la URL del servidor sale como `https://sharebox-api.onrender.com`, gracias a `forward-headers-strategy` (Fase 9) |
| Usuario demo | Login OK; grupo con 4 miembros; 5 posts con pósters de TMDb |
| Ranking | ana 21, beto 14, demo 12, carla 7 |
| Visitante puntúa y deshace | Puntuar Amélie con 5 → media 4,0 (3 votos); quitarla → ranking de carla vuelve a 7 |
| Búsqueda en TMDb | Funciona |
| Sin token / demo borra el grupo | 401 `UNAUTHORIZED` / 403 `INSUFFICIENT_ROLE` |
| JSON malformado / ruta inexistente | 400 / 404 con el formato de la Sección 10 |
| 6 logins fallidos | 5 × 401 y después 429 con `Retry-After: 900` |
| CORS desde un origen ajeno | 403 |
| Ya despierta | 0,09-0,18 s por petición |

**Cómo funciona conceptualmente.** La verificación dejó la demo **como estaba**: la puntuación de prueba se quitó al terminar. En un entorno compartido con otras personas, una prueba no debe dejar rastro.

**Ejemplo aislado:** una "prueba de humo" (*smoke test*) tras cada despliegue: unas pocas peticiones clave que confirman que lo esencial funciona.

**Ejemplo en el proyecto:** la tabla de arriba.

---

## Resumen de conceptos nuevos

1. Elegir un PaaS con datos vigentes para un objetivo concreto (gratis ahora, de pago después), y el coste del apagado por inactividad (*cold start*).
2. Una base de datos gestionada y separada (Neon): datos con un ciclo de vida independiente de la app, suspensión automática, `sslmode=require` y conexión directa.
3. Infraestructura como código (`render.yaml`) con secretos generados (`generateValue`) o introducidos fuera de Git (`sync: false`).
4. Despliegue continuo condicionado a la CI (`autoDeployTrigger: checksPass`): el ciclo CI/CD completo.
5. Simular en local las limitaciones de producción (`--cpus 0.1 --memory 512m`) y medir antes de desplegar.
6. El compilador JIT de la JVM (C1/C2), `-XX:TieredStopAtLevel=1` para poca CPU, `JAVA_TOOL_OPTIONS` por entorno, y por qué se descartó la *lazy initialization*.
7. Datos de demo con `ApplicationRunner` y `@Profile`, a través de los servicios reales, con mínimo privilegio para unas credenciales públicas.
8. Idempotencia paso a paso frente a idempotencia gruesa, fallos parciales que se reparan solos, y un cargador que no bloquea el arranque.
9. Eventos de aplicación de Spring para desacoplar módulos y evitar un ciclo, y el orden correcto para arreglar un fallo (test rojo → arreglo → verde).
10. Diagnosticar un fallo en producción sin ver los logs (síntomas → hipótesis → confirmación) y un vigilante en segundo plano.
11. Verificar una demo pública sin dejar rastro.
