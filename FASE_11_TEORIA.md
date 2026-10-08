# Fase 11 — Teoría: integración continua con GitHub Actions

Este documento recoge los conceptos que aparecen por primera vez en la Fase 11 (integración continua), comparando el código de la Fase 11 (commit `9571c1c`) contra el de la Fase 10 (`250c107`). Todo lo relativo a CI es nuevo en el proyecto. Lo único que no se explica es la sintaxis YAML básica, ya usada en `application.yml` desde la Fase 0.

Como pediste, el documento tiene **dos partes**:

- **Parte A — El proceso completo, paso a paso:** qué se hizo, en qué orden y por qué.
- **Parte B — Los conceptos:** cada uno con el formato habitual (qué es, para qué, por qué aquí, cómo funciona, ejemplo aislado y ejemplo en el proyecto), ordenados de más básicos a más avanzados.

---

# Parte A — El proceso completo, paso a paso

| # | Paso | Por qué |
|---|---|---|
| 1 | Crear la rama `Post-fase-11` desde `Post-fase-10` | La convención de ramas por fase. |
| 2 | Buscar problemas que solo existen en Linux: permiso de ejecución y fin de línea de `mvnw` | Desarrollas en Windows, pero la CI se ejecuta en Linux. Hay errores que tu máquina nunca te mostrará. |
| 3 | **Hallazgo real:** `mvnw` guardado en Git como `100644` (no ejecutable). Corregido a `100755` con `git update-index --chmod=+x mvnw` | En Linux, `./mvnw` habría fallado con `Permission denied` y la CI nunca habría llegado a ejecutar un test. |
| 4 | **Falsa alarma:** una primera comprobación parecía mostrar fines de línea Windows (CR) en `mvnw`. Repetida con un método fiable (contar bytes CR), dio **0** | Mi primera comprobación estaba mal planteada. Antes de "arreglar" algo, hay que medirlo bien. |
| 5 | Consultar en la API de GitHub las versiones **actuales** de las *actions* oficiales, y en la API de Adoptium que existe Temurin 25 | De memoria habría escrito `checkout@v4`, cuando la actual es la v7. Las versiones cambian; se comprueban. |
| 6 | Escribir `.github/workflows/ci.yml` | El archivo que le dice a GitHub qué ejecutar y cuándo. |
| 7 | Validarlo con **actionlint** (0 errores), y comprobar que actionlint detecta un error deliberado | Detectar errores del workflow **antes** de subirlo, sin esperar a que falle en GitHub. Y no fiarse de un validador que nunca se ha visto fallar. |
| 8 | Ejecutar en local el **mismo comando** que la CI (`./mvnw -B verify`), sin `JWT_SECRET` ni `TMDB_API_KEY` en el entorno: 70/70 | Si falla en local, fallará en la CI. Y sin esas variables, para reproducir lo que verá el servidor. |
| 9 | Commit en local | Ciclo habitual. |
| 10 | Descubrir que el repositorio es **privado** (la API pública de GitHub responde 404) | Sin credenciales no puedo leer los resultados de la CI: tenías que verlos tú en la pestaña Actions. |
| 11 | Pedirte permiso para hacer push (la única forma de que la CI se ejecute) y para un experimento de control | Push solo con tu consentimiento. |
| 12 | Push de `Post-fase-11`, y push de una rama **temporal** `ci-control` con un test que falla a propósito | Ver la CI en **verde** cuando todo está bien y en **rojo** cuando no. |
| 13 | Confirmaste: verde en `Post-fase-11` (70 tests), rojo en `ci-control` con el artefacto `surefire-reports` | La CI funciona, y también detecta y reporta los fallos. |
| 14 | Borrar `ci-control` en GitHub y en local | Era un experimento: no debe quedar rastro en el historial de las ramas reales. |
| 15 | Avanzar `main` por *fast-forward* y escribir este documento | Cierre de fase. |

---

# Parte B — Los conceptos

## 1. Integración continua (CI)

**Qué es.** La práctica de que un servidor **compile y ejecute los tests automáticamente** cada vez que alguien sube cambios al repositorio, y avise si algo se rompe.

**Para qué sirve.** Para no depender de que alguien se acuerde de ejecutar los tests antes de subir código. Tiene tres beneficios:
- Un fallo se detecta **en minutos**, asociado al commit exacto que lo introdujo.
- Garantiza que el proyecto funciona en una máquina **limpia**, no solo en la tuya, que acumula configuraciones, cachés y variables que nadie más tiene.
- En un portfolio, es una señal visible de que el proyecto se mantiene con disciplina.

**Por qué se ha usado en este proyecto.** El plan la colocó justo después de los tests de integración y **antes** de seguir añadiendo funcionalidad (límite de login, OpenAPI, Docker...), para que cada fase posterior quede protegida: si alguna rompe algo anterior, la CI lo dirá.

**Cómo funciona conceptualmente.** Hay tres piezas:
1. **Un disparador:** un `push`, un `pull request`...
2. **Una máquina nueva:** se crea para cada ejecución y se destruye al terminar.
3. **Una receta:** descargar el código, instalar Java, ejecutar los tests.

El resultado es binario: **verde** (todo bien) o **rojo** (algo falló).

**Ejemplo aislado:**

```
git push  ──►  GitHub detecta el push  ──►  arranca una máquina Linux nueva
          ──►  descarga el código, instala Java, ejecuta los tests  ──►  ✅ o ❌
```

**Ejemplo en el proyecto:** cada push a cualquier rama (`Post-fase-11`, `main`...) ejecuta los 70 tests, unitarios y de integración, en un servidor de GitHub.

---

## 2. Anatomía de GitHub Actions: workflow, evento, job, runner, step y action

**Qué es.** El vocabulario de GitHub Actions:

| Término | Qué es | En nuestro `ci.yml` |
|---|---|---|
| **Workflow** | Un archivo YAML en `.github/workflows/` que describe un proceso automático | `ci.yml`, llamado `CI` |
| **Evento** (`on:`) | Qué lo dispara | `push` a cualquier rama y `pull_request` |
| **Job** | Un conjunto de pasos que se ejecutan en la misma máquina | `test` |
| **Runner** (`runs-on:`) | La máquina donde se ejecuta el job | `ubuntu-latest`: una máquina virtual Linux nueva, de GitHub |
| **Step** | Un paso del job: o ejecuta un comando (`run:`) o usa una *action* (`uses:`) | 4 pasos |
| **Action** | Un paso reutilizable publicado por otros, como una librería | `actions/checkout`, `actions/setup-java`, `actions/upload-artifact` |

**Para qué sirve conocerlo.** Para leer y escribir cualquier workflow, y para entender un log de ejecución, que se organiza exactamente así: workflow → job → steps.

**Por qué se ha usado en este proyecto.** El código ya vive en GitHub, y GitHub Actions viene integrado: no hace falta otra cuenta ni otro servicio.

**Cómo funciona conceptualmente.** GitHub lee todos los YAML de `.github/workflows/` de la rama que recibe el push. Si el evento coincide con su `on:`, reserva un runner, ejecuta los steps en orden y se detiene en el primero que falle (salvo los marcados para ejecutarse precisamente en caso de fallo, sección 9). Cada step es un proceso: si termina con código de salida distinto de 0, falla.

**Ejemplo aislado:**

```yaml
name: Saludo
on: push
jobs:
  saludar:
    runs-on: ubuntu-latest
    steps:
      - run: echo "Hola desde un servidor de GitHub"
```

**Ejemplo en el proyecto** ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)), la parte central:

```yaml
on:
  push:
    branches: ["**"]   # cualquier rama, incluidas las que llevan "/" en el nombre
  pull_request:

jobs:
  test:
    runs-on: ubuntu-latest
    timeout-minutes: 15
    steps:
      - name: Descargar el código
        uses: actions/checkout@v7
      - name: Instalar Java 25 (Temurin) con caché de dependencias Maven
        uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: "25"
          cache: maven
      - name: Compilar y ejecutar los tests
        run: ./mvnw -B verify
```

Dos detalles:
- **`checkout` es necesario** porque el runner empieza **vacío**: ni siquiera tiene el código.
- **`timeout-minutes: 15`** evita que un test colgado consuma una hora de máquina. La suite tarda unos 20 segundos en local.

---

## 3. El ciclo de vida de Maven: por qué `verify` y por qué `-B`

**Qué es.** Maven organiza la construcción en **fases** que se ejecutan siempre en orden: `validate → compile → test → package → verify → install → deploy`. Pedir una fase ejecuta también **todas las anteriores**. `-B` (*batch mode*) le dice a Maven que no hay una persona delante.

**Para qué sirve.**
- **`test`** compila y ejecuta los tests.
- **`verify`** hace lo mismo, además **empaqueta el jar** y ejecuta cualquier comprobación configurada para después del empaquetado.
- **`-B`** produce logs limpios y nunca se queda esperando una respuesta del usuario: sin barras de progreso de descargas que llenan el log con miles de líneas.

**Por qué se ha usado en este proyecto.** `verify` comprueba también que el jar se **puede construir**, y ese jar es exactamente lo que necesitarán la Fase 14 (Docker) y la Fase 15 (despliegue). Un proyecto cuyos tests pasan pero que no se empaqueta no está bien. En local, `./mvnw -B verify` dio `Tests run: 70` y `Building jar ... BUILD SUCCESS` en unos 20 segundos.

**Cómo funciona conceptualmente.** Si cualquier test falla, Maven se detiene en la fase `test`, no llega a `package` y termina con código de salida distinto de 0. Ese código es lo que hace que el step, y con él toda la ejecución, se ponga en rojo. No hay que programar nada para "detectar fallos": es el contrato entre Maven y GitHub Actions.

**Ejemplo aislado:**

```bash
mvn test      # compile + test
mvn package   # compile + test + jar
mvn verify    # compile + test + jar + comprobaciones posteriores
```

**Ejemplo en el proyecto:** el step `Compilar y ejecutar los tests` → `run: ./mvnw -B verify`.

Se usa `./mvnw` (el *Maven Wrapper*) en vez de `mvn` para que la CI use **la misma versión de Maven** que tú, sin depender de cuál tenga instalada el runner.

---

## 4. Una CI sin secretos: el diseño de las fases anteriores lo hace posible

**Qué es.** Un workflow puede recibir secretos (claves, contraseñas) a través de la configuración del repositorio. El nuestro **no necesita ninguno**, y eso no es casualidad: es consecuencia de decisiones de las Fases 9 y 10.

**Para qué sirve.** Cada secreto que se entrega a la CI es un secreto más que puede filtrarse: en un log, en un workflow mal escrito o en el código de una *action* de terceros. El secreto más seguro es el que no hace falta.

**Por qué se ha usado en este proyecto.** Lo que normalmente exigiría secretos se resolvió de antemano:

| Lo que la app necesitaría | Cómo lo obtiene la CI sin secreto | Desde |
|---|---|---|
| `JWT_SECRET` | Los tests aportan uno propio de prueba (`@SpringBootTest(properties = ...)`) | Fase 9 |
| Base de datos | Testcontainers crea un Postgres desechable en el runner | Fase 10 |
| `TMDB_API_KEY` | `TmdbClient` está sustituido por un `@MockitoBean`; ningún test sale a Internet | Fase 10 |

Por eso la verificación en local se hizo **sin** `JWT_SECRET` ni `TMDB_API_KEY` en el entorno: para reproducir exactamente lo que vería la CI.

**Cómo funciona conceptualmente.** El runner `ubuntu-latest` trae Docker instalado, así que Testcontainers funciona allí igual que en tu máquina, y la API key de TMDb nunca sale de tu entorno. Esto mantiene la regla del proyecto: **ningún secreto en el repositorio**, y en este caso tampoco en la configuración de GitHub.

**Ejemplo aislado** (lo que habría sido necesario si los tests llamaran a TMDb de verdad):

```yaml
- run: ./mvnw -B verify
  env:
    TMDB_API_KEY: ${{ secrets.TMDB_API_KEY }}   # NO lo necesitamos
```

**Ejemplo en el proyecto:** el comentario del step en [`ci.yml`](.github/workflows/ci.yml):

```yaml
# No hacen falta secretos: los tests aportan su propio JWT_SECRET de prueba, mockean TMDb
# y levantan Postgres con Testcontainers (Docker ya viene instalado en ubuntu-latest).
```

---

## 5. Caché de dependencias entre ejecuciones

**Qué es.** Cada ejecución empieza en una máquina vacía, así que, sin caché, Maven descargaría **cada vez** todas las dependencias (Spring, Hibernate, Testcontainers...), cientos de megas. La caché guarda la carpeta `~/.m2/repository` al terminar una ejecución y la restaura al empezar la siguiente.

**Para qué sirve.** Para que las ejecuciones sean más rápidas y no dependan de que Maven Central responda en ese momento.

**Por qué se ha usado en este proyecto.** `actions/setup-java` lo resuelve con una sola línea: `cache: maven`. Por eso la **primera** ejecución tarda más (descarga todo) y las siguientes menos.

**Cómo funciona conceptualmente.** La caché se identifica con una "clave" calculada a partir del contenido de `pom.xml`. Mientras el `pom.xml` no cambie, se reutiliza la misma; si añades o cambias una dependencia, la clave cambia y se genera una nueva. Así nunca se usan dependencias desactualizadas.

**Ejemplo aislado:**

```yaml
- uses: actions/setup-java@v6
  with:
    distribution: temurin
    java-version: "21"
    cache: gradle      # lo mismo para un proyecto Gradle
```

**Ejemplo en el proyecto:** `cache: maven` en el step de `setup-java`.

La imagen `postgres:16` que usa Testcontainers **no** se guarda en esta caché: se descarga en cada ejecución. Es un coste aceptable, de pocos segundos en los servidores de GitHub.

---

## 6. Windows frente a Linux: el permiso de ejecución en Git y los fines de línea

**Qué es.** Dos diferencias entre sistemas operativos que rompen proyectos cuando pasan de Windows a Linux:

- **Permiso de ejecución.** En Linux, un archivo solo puede ejecutarse como programa (`./mvnw`) si tiene el permiso de ejecución. Git guarda ese permiso con el modo del archivo: **`100755`** (ejecutable) o **`100644`** (normal). El sistema de archivos de Windows no tiene ese concepto, así que Git en Windows no lo actualiza solo.
- **Fin de línea.** Windows termina las líneas con dos caracteres, `\r\n` (CRLF); Linux, con uno, `\n` (LF). Un script de shell con CRLF falla en Linux con errores muy confusos (`/bin/sh^M: bad interpreter`). El archivo `.gitattributes` le dice a Git qué fin de línea usar para cada tipo de archivo.

**Para qué sirve saberlo.** Para no descubrir estos errores al primer despliegue o a la primera ejecución de la CI.

**Por qué se ha usado en este proyecto.**
- **Permiso: problema real.** `git ls-files -s mvnw` mostró `100644`. En el runner Linux, el step `./mvnw -B verify` habría fallado con `Permission denied` **antes de ejecutar un solo test**. En tu Windows nunca se habría notado, porque allí usas `mvnw.cmd`. Corregido con:

  ```bash
  git update-index --chmod=+x mvnw    # cambia el modo en Git a 100755 sin tocar el contenido
  ```

  El commit lo refleja como `mvnw | 0`: cero líneas cambiadas, solo el modo.
- **Fin de línea: falsa alarma.** Mi primera comprobación (`od -c | grep`) parecía encontrar caracteres `\r`. Repetida con un método fiable, contando los bytes CR directamente (`tr -cd '\r' | wc -c`), dio **0**, tanto en el repositorio como en el disco. El `.gitattributes` del proyecto (generado por Spring Initializr) ya fuerza LF en `mvnw` y CRLF en los `.cmd`. No había nada que arreglar: medir bien antes de cambiar evitó un "arreglo" innecesario.

**Cómo funciona conceptualmente.**

```
.gitattributes
/mvnw text eol=lf      # mvnw siempre con LF en el disco (lo ejecuta Linux)
*.cmd text eol=crlf    # los .cmd siempre con CRLF (los ejecuta Windows)
```

Los avisos `LF will be replaced by CRLF the next time Git touches it` que salen en cada commit son esta misma maquinaria trabajando en tus archivos Java. Son inofensivos: en el repositorio se guardan siempre normalizados.

**Ejemplo aislado:**

```bash
git ls-files -s script.sh          # 100644 -> no ejecutable para Git
git update-index --chmod=+x script.sh
git ls-files -s script.sh          # 100755 -> ejecutable en cualquier clon Linux
```

**Ejemplo en el proyecto:**

```
antes:   100644 bd8896bf... 0	mvnw
después: 100755 bd8896bf... 0	mvnw      (mismo contenido, distinto modo)
```

---

## 7. Versionar las *actions*: comprobar la versión actual y qué significa `@v7`

**Qué es.** Al usar una action se indica qué versión: `actions/checkout@v7`. Ese `v7` es una **etiqueta mayor**: apunta a la última versión `7.x.y` y su autor la va moviendo conforme publica correcciones.

**Para qué sirve elegir bien.** Una versión mayor antigua puede dejar de funcionar cuando GitHub retire la versión de Node.js en que se ejecuta, y no recibe correcciones. Una mayor nueva puede traer cambios incompatibles.

**Por qué se ha usado en este proyecto.** Consulté la API pública de GitHub en lugar de escribir las versiones de memoria. De memoria habría puesto `checkout@v4`; la realidad en octubre de 2026:

| Action | Última versión | Publicada |
|---|---|---|
| `actions/checkout` | v7.0.1 | 2026-07-20 |
| `actions/setup-java` | v6.0.1 | 2026-09-09 |
| `actions/upload-artifact` | v7.0.2 | 2026-10-07 |

También se comprobó en la API de Adoptium que existe **Temurin 25** (25.0.4): la CI usa el mismo Java 25 que tu máquina.

**Cómo funciona conceptualmente (y la alternativa más estricta).** Una etiqueta como `@v7` es cómoda y recibe correcciones automáticamente, pero implica confiar en que su autor no la mueva a algo malicioso. La alternativa más segura es fijar el **hash del commit** exacto (`actions/checkout@<40 caracteres>`), que es inmutable. Así se protege la **cadena de suministro**, a cambio de tener que actualizarla a mano o con un bot. Aquí se usan etiquetas mayores porque las tres *actions* son oficiales de GitHub, que es la práctica habitual; con *actions* de terceros conviene fijar el hash.

**Ejemplo aislado:**

```yaml
uses: actions/checkout@v7                                          # etiqueta mayor: cómoda, se mueve
uses: actions/checkout@1234567890abcdef1234567890abcdef12345678    # hash: inmutable
```

**Ejemplo en el proyecto:** `actions/checkout@v7`, `actions/setup-java@v6`, `actions/upload-artifact@v7`.

---

## 8. Seguridad y eficiencia del workflow: `permissions` y `concurrency`

**Qué es.**
- **`permissions`**: cada ejecución recibe un token (`GITHUB_TOKEN`) para actuar sobre el repositorio. Este bloque limita qué puede hacer ese token.
- **`concurrency`**: agrupa ejecuciones y, con `cancel-in-progress`, cancela la anterior del mismo grupo cuando empieza una nueva.

**Para qué sirve.**
- **`permissions`** aplica el **principio de mínimo privilegio**. Si algún día una *action* comprometida se ejecutara en la CI, solo podría **leer** el código, no modificarlo, ni crear *releases*, ni tocar otras configuraciones.
- **`concurrency`** evita gastar minutos de máquina en verificar un commit que ya ha quedado obsoleto.

**Por qué se ha usado en este proyecto.**
- **Permisos:** el workflow solo descarga código y ejecuta tests, así que no necesita escribir nada. Según la configuración del repositorio, el token podría tener permisos de escritura por defecto; declararlo explícitamente no depende de esa configuración.
- **Concurrencia:** si haces tres push seguidos a `Post-fase-12`, solo interesa el resultado del último. Además, el repo es privado y los repos privados tienen una **cuota mensual de minutos** de Actions en el plan gratuito, así que no desperdiciarlos importa.

**Cómo funciona conceptualmente.** `group: ci-${{ github.ref }}` crea un grupo por rama (`github.ref` vale, por ejemplo, `refs/heads/Post-fase-11`). Así, las ejecuciones de ramas distintas **no** se cancelan entre sí; solo se cancela la anterior de la **misma** rama.

**Ejemplo aislado:**

```yaml
permissions:
  contents: read
  pull-requests: write   # solo si el workflow tuviera que comentar en pull requests
```

**Ejemplo en el proyecto:**

```yaml
concurrency:
  group: ci-${{ github.ref }}
  cancel-in-progress: true

permissions:
  contents: read
```

---

## 9. Artefactos: guardar evidencias solo cuando algo falla

**Qué es.** Un **artefacto** es un archivo o carpeta que el workflow sube para poder descargarlo después desde la página de la ejecución. La condición **`if: failure()`** hace que un step se ejecute **solo** si alguno anterior ha fallado.

**Para qué sirve.** La máquina de la CI se destruye al terminar. Si un test falla allí y no en tu máquina, necesitas los informes **completos** de esa ejecución para entender por qué, no solo el resumen del log.

**Por qué se ha usado en este proyecto.** Maven Surefire escribe un informe por clase de test en `target/surefire-reports/`, con la traza completa de cada fallo. Ya lo usamos en la Fase 10 para ver el `but was: 40` del experimento de control. Ahora la CI hace lo mismo y lo guarda **7 días**: suficiente para investigar, sin acumular archivos.

**Cómo funciona conceptualmente.** Por defecto, un step solo se ejecuta si todos los anteriores tuvieron éxito. `if: failure()` invierte eso. En la ejecución verde este step **se salta**; en la roja (`ci-control`) se ejecutó y subió el artefacto `surefire-reports`, que confirmaste que aparecía.

**Ejemplo aislado:**

```yaml
- name: Guardar capturas de pantalla de los tests de interfaz
  if: failure()
  uses: actions/upload-artifact@v7
  with:
    name: screenshots
    path: build/screenshots/
```

**Ejemplo en el proyecto:**

```yaml
- name: Guardar los informes de tests si algo falla
  if: failure()
  uses: actions/upload-artifact@v7
  with:
    name: surefire-reports
    path: target/surefire-reports/
    retention-days: 7
```

---

## 10. Validación estática del workflow con actionlint (y su control)

**Qué es.** **actionlint** es un analizador de workflows de GitHub Actions. Lee el YAML **sin ejecutarlo** y detecta errores: claves que no existen, expresiones `${{ }}` mal escritas, propiedades inexistentes o tipos incorrectos. Es lo que el compilador de Java hace con tu código, pero para workflows.

**Para qué sirve.** Sin él, la única forma de saber si un workflow tiene un error es subirlo y esperar a que falle en GitHub. Cada intento cuesta un commit, un push y minutos de espera.

**Por qué se ha usado en este proyecto.** Se ejecutó con su imagen de Docker, sin instalar nada en tu máquina:

```bash
docker run --rm -v "$(pwd -W):/repo" -w /repo rhysd/actionlint:latest -no-color -verbose
# Found total 0 errors ... for .github/workflows/ci.yml
```

Por el camino cometí un error **mío**: pasé una opción inexistente (`-color=never`), y actionlint respondió con su ayuda y código de salida 2. Lo corregí a `-no-color`. Leer los códigos de salida evita confundir "la herramienta no se ejecutó bien" con "el archivo tiene errores".

**El control.** Un "0 errores" de una herramienta que nunca has visto fallar no demuestra mucho. Por eso le pasé una **copia** del workflow con un error deliberado (`github.reff` en vez de `github.ref`), sin tocar el archivo real. La detectó con la línea y la columna exactas:

```
<stdin>:12:17: property "reff" is not defined in object type {...}
12 |   group: ci-${{ github.reff }}
```

**Cómo funciona conceptualmente.** actionlint conoce el esquema oficial de GitHub Actions: qué claves admite cada nivel y qué propiedades tiene cada contexto (`github`, `env`, `secrets`...). Compara el archivo con ese esquema.

**Ejemplo aislado:**

```yaml
runs-on: ubuntu-latst    # actionlint: label "ubuntu-latst" is unknown
```

**Ejemplo en el proyecto:** las dos ejecuciones descritas: 0 errores en el archivo real y 1 error detectado en la copia con el fallo deliberado.

---

## 11. Verificar una CI de verdad: verde, rojo y una rama de control temporal

**Qué es.** Una CI solo es útil si se pone **en rojo cuando algo está mal**. Ver una ejecución verde no lo demuestra: también saldría verde una CI que, por ejemplo, no ejecutara ningún test. El experimento de control de las Fases 7-10 se aplica aquí a la propia CI.

**Para qué sirve.** Para tener la certeza de que el rojo **llega** cuando debe, y de que el diagnóstico (el artefacto) está disponible en ese momento.

**Por qué se ha hecho así en este proyecto.** Se usó una rama **temporal**, `ci-control`, por tres motivos:
- **No ensucia el historial.** El commit con el test roto no entra en ninguna rama `Post-fase-N` ni en `main`.
- **Prueba el trigger real.** Las dos ramas recibieron un `push` normal, así que se probó el disparador tal como funcionará siempre.
- **Se borra sin dejar rastro.** `git push origin --delete ci-control` y `git branch -D ci-control`.

El test de control era deliberadamente trivial y evidente:

```java
// EXPERIMENTO DE CONTROL (rama temporal ci-control): este test falla a propósito...
assertThat(1 + 1).as("fallo deliberado de control").isEqualTo(3);
```

**Cómo funciona conceptualmente.** Resultado que confirmaste en la pestaña Actions:

| Rama | Resultado | Evidencia |
|---|---|---|
| `Post-fase-11` | ✅ Verde | `Tests run: 70, Failures: 0` |
| `ci-control` | ❌ Rojo | Fallo `fallo deliberado de control` + artefacto `surefire-reports` disponible |

Con esto quedan probadas cuatro cosas: el disparador, el job completo, que un test fallido produce rojo y que el step condicionado a fallos (sección 9) funciona.

**Ejemplo aislado:**

```bash
git switch -c control && <romper algo a propósito> && git commit -am "TEMPORAL" && git push -u origin control
# ...comprobar el rojo en la CI...
git switch main && git push origin --delete control && git branch -D control
```

**Ejemplo en el proyecto:** las dos ejecuciones de la tabla, y la rama `ci-control`, que ya no existe ni en GitHub ni en local.

---

## 12. Repositorio privado: qué implica para la CI

**Qué es.** Un repositorio de GitHub puede ser **público** o **privado**. Eso cambia quién puede ver el código, las ejecuciones de la CI y sus indicadores.

**Para qué sirve saberlo.** Para planificar lo que falta del portfolio.

**Por qué es relevante en este proyecto.** Lo descubrimos al consultar la API pública de GitHub: `https://api.github.com/repos/Jorge9DY/sharebox-api` respondió **404**, que es lo que GitHub responde a quien no está autenticado cuando pregunta por un repo privado. Consecuencias:
- **No pude leer los resultados de la CI**: tuviste que verlos tú en la pestaña Actions y contármelos.
- **El *badge* de estado no se verá** para quien no tenga acceso al repo.
- **Los repos privados tienen una cuota mensual de minutos de Actions** en el plan gratuito; en los públicos, los runners estándar son gratuitos.

**Cómo funciona conceptualmente.** Hacer público el repo es decisión tuya y está prevista para la **Fase 16**, junto con el README. Antes conviene repasar que no haya nada que no deba ser público. La regla de las fases anteriores (ningún secreto en archivos) es justo lo que lo hace posible. Ojo: el **historial** también se publica, incluido el antiguo `JWT_SECRET` por defecto que vimos en la Fase 9. Es inofensivo porque nunca protegió nada real y ya no se usa.

**Ejemplo aislado** (el *badge* que irá en el README):

```markdown
![CI](https://github.com/Jorge9DY/sharebox-api/actions/workflows/ci.yml/badge.svg)
```

**Ejemplo en el proyecto:** ese *badge* se añadirá en la Fase 16, cuando exista el README.

---

## Resumen de conceptos nuevos

1. Integración continua: verificación automática en una máquina limpia en cada push, y por qué va antes del resto del plan.
2. Anatomía de GitHub Actions: workflow, evento, job, runner, step y action, aplicados a `ci.yml`.
3. El ciclo de vida de Maven (`verify` también empaqueta el jar), `-B` para logs limpios, el wrapper `./mvnw` y cómo un código de salida distinto de 0 pone la CI en rojo.
4. Una CI sin secretos, consecuencia directa del diseño de las Fases 9 y 10.
5. Caché de dependencias Maven entre ejecuciones (`cache: maven`) y su clave basada en `pom.xml`.
6. Diferencias Windows/Linux: el modo `100644`/`100755` en Git (`git update-index --chmod=+x`, el fallo real que se corrigió) y los fines de línea con `.gitattributes` (la falsa alarma y cómo medir bien).
7. Versionar las *actions*: consultar la versión actual en vez de usar la memoria, qué significa una etiqueta mayor y la alternativa de fijar el hash.
8. `permissions` (mínimo privilegio del `GITHUB_TOKEN`) y `concurrency` (cancelar ejecuciones obsoletas por rama).
9. Artefactos con `if: failure()` para conservar los informes de Surefire de una máquina que se destruye.
10. Validación estática con actionlint, incluidos el error de uso propio y el control con un fallo deliberado.
11. Verificar la CI en verde **y** en rojo con una rama de control temporal que se borra después.
12. Qué implica un repositorio privado: resultados no visibles sin acceso, *badge* oculto, cuota de minutos, y qué revisar antes de hacerlo público.
