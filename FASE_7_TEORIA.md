# Fase 7 — Teoría: conceptos nuevos respecto a las Fases 1-6

Este documento recoge **solo** los conceptos de programación que aparecen por primera vez en la Fase 7 (roles avanzados, expulsión con *soft delete* y regla del último admin), comparando el código de la Fase 7 (commit `4602711`) contra el de la Fase 6 (`073c740`) y las fases anteriores.

No se repiten aquí: los verbos `@PatchMapping`/`@DeleteMapping` y la respuesta `204 No Content` (Fase 2, sección 7), Bean Validation en el record `UpdateRoleRequest` (`@NotNull`, Fases 1 y 4), la jerarquía `ApiException` (`LastAdminException` es una subclase más, con 409 igual que los duplicados de la Fase 1), *dirty checking* (Fase 2, sección 3: `changeRole`, `markRemoved` y `reactivate` modifican la entidad sin llamar a `save()`), `@Enumerated` (Fase 2, sección 1), `@Query` con `@Param` (Fase 2, sección 9), los métodos derivados de Spring Data como `countByGroupIdAndRoleAndStatus` (es el mismo mecanismo que `findBy...`/`existsBy...`, usado desde las Fases 1 y 2), los accesores `getXOrThrow` entre módulos (Fase 5, sección 5), la condición de carrera de "actualización perdida" en su forma general (Fase 5, sección 4 — aquí se estudia una variante distinta), ni las técnicas de Mockito ya vistas (`doThrow`, `never()`, `ReflectionTestUtils`).

Está ordenado de los conceptos más básicos a los más avanzados.

---

## 1. *Soft delete* (borrado lógico) frente a borrado físico

**Qué es.** Hay dos maneras de "quitar" algo de una tabla. El **borrado físico** ejecuta `DELETE FROM ...`: la fila desaparece. El **borrado lógico** (*soft delete*) no borra nada: cambia una columna de estado (aquí `status = 'REMOVED'`) y deja que el resto del sistema trate esa fila como "no existe" cuando corresponda.

**Para qué sirve.** Conservar el histórico (qué pasó y con cuántos puntos) y poder deshacerlo, a cambio de que todo el código que significa "los miembros actuales" tenga que filtrar por estado.

**Por qué se ha usado en este proyecto.** Lo decide la Sección 3 de la spec: *"Soft delete (`status = REMOVED`), posts y ratings se conservan siempre — evita pérdida de histórico y evita que un admin vacíe el ranking expulsando gente"*. En concreto, `total_score` vive **solo** en la fila de `group_members`; los posts y las puntuaciones cuelgan de `users` y `groups`, no de esa fila. Si la expulsión borrara la fila, el score se perdería, y los posts del expulsado seguirían existiendo sin ninguna membresía asociada.

El esquema ya lo anticipaba desde la Fase 0 (`status ... CHECK (status IN ('ACTIVE', 'REMOVED'))`) y el enum `MemberStatus` existe desde la Fase 2, pero hasta ahora nada ponía una fila en `REMOVED`: lo nuevo en esta fase es **usarlo**.

**Cómo funciona conceptualmente.** El coste del *soft delete* es que la responsabilidad pasa a quien **lee**: cada consulta que quiera decir "miembros vigentes" debe incluir `status = ACTIVE`. En este proyecto esos filtros ya estaban escritos (listado de miembros, ranking, `requireActiveMember`/`requireAdmin`, "mis grupos"), así que expulsar a alguien tiene tres efectos sin tocar ninguna de esas clases: desaparece del listado y del ranking, y recibe 403 en los recursos del grupo. Sus posts siguen visibles.

El único sitio donde un filtro por `ACTIVE` resultó ser una suposición incorrecta se explica en la sección 3.

**Ejemplo aislado:**

```java
// Borrado físico: la fila desaparece
pedidoRepository.delete(pedido);

// Borrado lógico: la fila se queda, solo cambia de estado (dirty checking hace el UPDATE)
pedido.markCancelled();
// ...y toda consulta de "pedidos vigentes" filtra: WHERE status = 'ACTIVE'
```

**Ejemplo en el proyecto** ([`GroupMember.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMember.java) y [`GroupMemberService.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMemberService.java)):

```java
// GroupMember.java
public void markRemoved() {
    this.status = MemberStatus.REMOVED;
}

// GroupMemberService.java
@Transactional
public void removeMember(Long groupId, Long targetUserId, Long currentUserId) {
    // ...bloqueo, permisos, regla del último admin...
    target.markRemoved();   // no hay ningún groupMemberRepository.delete(...)
}
```

Y el test comprueba justo las dos cosas que importan: que no se borra nada y que el score se conserva ([`GroupMemberServiceTest.java`](src/test/java/com/sharebox/sharebox_api/modules/groups/GroupMemberServiceTest.java)):

```java
verify(groupMemberRepository, never()).delete(any());
assertThat(target.getTotalScore()).isEqualTo(7); // el score se conserva
```

---

## 2. Reactivar la fila en vez de insertar otra (UNIQUE + soft delete)

**Qué es.** Cuando una tabla tiene una constraint `UNIQUE` sobre la "identidad" de la fila y además usas *soft delete*, la fila "borrada" sigue ocupando ese hueco. Aquí `UNIQUE (group_id, user_id)` (Fase 0) impide que exista una segunda fila para el mismo usuario en el mismo grupo, esté activa o no. Si quieres que esa persona vuelva, no puedes insertar: tienes que **reactivar la fila que ya existe**.

**Para qué sirve.** Permitir "volver" sin violar la constraint, y conservar de paso lo que la fila ya acumulaba.

**Por qué se ha usado en este proyecto.** Hasta la Fase 6 `invite` solo preguntaba "¿hay un miembro ACTIVO con este usuario?" (`existsBy...Status(ACTIVE)`): un expulsado no es activo, así que el código habría seguido hasta el `INSERT` y la base de datos lo habría rechazado por la constraint. Ahora `invite` busca la fila **sin filtrar por estado** y distingue tres casos:

| Situación de la fila | Qué hace `invite` |
|---|---|
| No existe | Inserta una nueva (`MEMBER`, score 0) |
| Existe y está `ACTIVE` | `AlreadyGroupMemberException` (409, como antes) |
| Existe y está `REMOVED` | La reactiva |

**Una decisión de diseño que no cubre la spec** (la tomé yo y puedes cambiarla): al reactivar, el `role` vuelve a `MEMBER` aunque antes fuera `ADMIN` (nadie recupera privilegios sin que otro admin se los dé), `joinedAt` se reinicia, y `totalScore` **se conserva**. Las alternativas serían un índice único parcial (`UNIQUE ... WHERE status = 'ACTIVE'`) para permitir filas nuevas — requeriría una migración Flyway nueva y repartiría el score entre varias filas — o borrar la fila vieja e insertar otra, que perdería el score.

**Cómo funciona conceptualmente.** Es una transición de estado sobre una fila existente, implementada en un método de la entidad. No hay `save()`: la entidad ya es gestionada por JPA y *dirty checking* emite el `UPDATE` al terminar la transacción.

**Ejemplo aislado:**

```java
Optional<Suscripcion> previa = suscripcionRepository.findByClienteIdAndPlanId(clienteId, planId); // sin filtrar estado
if (previa.isPresent()) {
    Suscripcion s = previa.get();
    if (s.isActiva()) throw new YaSuscritoException();
    s.reactivar();                 // la misma fila vuelve a estar viva
    return s;
}
return suscripcionRepository.save(new Suscripcion(clienteId, planId));
```

**Ejemplo en el proyecto** ([`GroupMemberService.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMemberService.java) y [`GroupMember.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMember.java)):

```java
Optional<GroupMember> existing = groupMemberRepository.findByGroupIdAndUserId(groupId, invitedUser.getId());
if (existing.isPresent()) {
    GroupMember membership = existing.get();
    if (membership.getStatus() == MemberStatus.ACTIVE) {
        throw new AlreadyGroupMemberException(request.email());
    }
    // Fue expulsado antes: UNIQUE(group_id, user_id) impide una segunda fila, así que se reactiva la misma.
    membership.reactivate();
    return toDto(membership);
}
```

```java
public void reactivate() {
    this.status = MemberStatus.ACTIVE;
    this.role = GroupRole.MEMBER;
    this.joinedAt = Instant.now();   // totalScore no se toca
}
```

---

## 3. Invariantes de datos, y accesores "con filtro" frente a "sin filtro"

**Qué es.** Una **invariante** es una condición sobre los datos que debe cumplirse siempre, sea cual sea la secuencia de operaciones que haya ocurrido. En este proyecto hay una desde la Fase 5: *el `total_score` de un miembro es la suma de las estrellas recibidas en sus posts del grupo*. Se mantiene de forma incremental: cada vez que alguien puntúa, edita o borra una puntuación, `RatingService` ajusta el contador del autor.

**Para qué sirve pensar en invariantes.** Cuando cambias una regla en un sitio, te dice qué otros sitios dependían, sin decirlo, de la regla anterior. La pregunta útil es: *"¿qué código mantiene esta invariante y qué suposiciones hace sobre los estados posibles?"*

**Por qué se ha usado en este proyecto.** `RatingService` (Fase 5) obtenía la membresía del autor con `getActiveMembershipOrThrow`. Mientras nadie pudiera estar `REMOVED` era correcto; con el *soft delete* deja de serlo: si el autor está expulsado, ese método lanza `ResourceNotFoundException` y los posts que dejó no se pueden puntuar, o —peor— el contador dejaría de actualizarse y, si luego lo reinvitan, su `total_score` ya no coincidiría con las estrellas recibidas. Decidimos juntos permitir que los posts de un expulsado sigan recibiendo puntuaciones y que su score se siga actualizando.

La solución son **dos accesores con significados distintos**:

- `getActiveMembershipOrThrow` — "¿es un miembro *vigente*?": para decisiones de acceso.
- `getMembershipOrThrow` — "dame *la fila* de este usuario en este grupo, esté en el estado que esté": para mantener la contabilidad.

**Cómo funciona conceptualmente.** La invariante se define sobre los **datos** (estrellas recibidas), no sobre el **estado de la persona**. Por eso el código que la mantiene no debe depender de filtros pensados para controlar el acceso. Es la misma idea de "accesor de acceso controlado entre módulos" de la Fase 5 (sección 5); lo nuevo es la distinción entre variantes con y sin filtro de estado.

**Ejemplo aislado:**

```java
// Invariante: cuenta.saldo = suma de todos sus movimientos (aunque la cuenta esté CERRADA)
cuentaService.getCuentaAbiertaOrThrow(id);  // ¿puede alguien operar con ella? -> solo ABIERTA
cuentaService.getCuentaOrThrow(id);         // ¿dónde apunto el movimiento contable? -> cualquier estado
```

**Ejemplo en el proyecto** ([`RatingService.java`](src/main/java/com/sharebox/sharebox_api/modules/ratings/RatingService.java), el único cambio fue de nombre de método, pero con consecuencias):

```java
// Antes (Fase 5):
GroupMember authorMembership = groupMemberService.getActiveMembershipOrThrow(groupId, post.getAuthor().getId());
// Ahora (Fase 7):
GroupMember authorMembership = groupMemberService.getMembershipOrThrow(groupId, post.getAuthor().getId());
```

Y el test que fija el comportamiento ([`RatingServiceTest.java`](src/test/java/com/sharebox/sharebox_api/modules/ratings/RatingServiceTest.java)): el autor está `REMOVED`, alguien puntúa con 4 estrellas, y su score pasa de 10 a 14 sin que su estado cambie.

---

## 4. Condición de carrera "comprobar y actuar" (*write skew*)

**Qué es.** En la Fase 5 (sección 4) vimos la **actualización perdida**: dos transacciones leen la *misma fila*, cada una calcula su resultado y la segunda en escribir pisa a la primera. Existe otro fallo de concurrencia, más sutil: dos transacciones **comprueban una regla leyendo un conjunto de filas** y luego cada una **modifica una fila *distinta***. Como ninguna fila es escrita por las dos, la base de datos no ve ningún conflicto, y cada decisión era correcta según lo que esa transacción veía; pero juntas rompen una regla que abarca varias filas. Se llama *write skew*.

**Para qué sirve entenderlo.** Porque el remedio habitual para la actualización perdida (proteger **la fila que modificas**) aquí no funciona: las filas son distintas. Y porque la spec daba por hecho que `@Transactional` era suficiente para la regla del último admin (Sección 8), y no lo es.

**Por qué es relevante aquí.** La regla "un grupo siempre tiene al menos un admin activo". Imagina un grupo con dos admins, A y B, que intentan degradarse mutuamente al mismo tiempo:

| Paso | Transacción 1 (A degrada a B) | Transacción 2 (B degrada a A) |
|---|---|---|
| 1 | `requireAdmin(A)`: A es ADMIN ✓ | `requireAdmin(B)`: B es ADMIN ✓ |
| 2 | cuenta admins activos = 2 → permitido | cuenta admins activos = 2 → permitido |
| 3 | `UPDATE` de la fila de **B** → MEMBER | `UPDATE` de la fila de **A** → MEMBER |
| 4 | `COMMIT` | `COMMIT` |

Resultado: **cero admins**. Lo medí sin protección alguna con 40 pares de peticiones simultáneas contra la API real: en **4 de los 40** el grupo acabó sin admins (ambas respuestas fueron `200`). Es una medición hecha en esta máquina, no un benchmark: la tasa depende del *timing*, pero basta para demostrar que el fallo es real.

**Cómo funciona conceptualmente.** El nivel de aislamiento por defecto (`READ_COMMITTED`) hace que cada sentencia vea lo que ya estaba confirmado (*committed*) cuando esa sentencia empezó. El `UPDATE` de la transacción 1 no está confirmado hasta el paso 4, así que el `count` de la transacción 2 en el paso 2 no lo ve. `@Transactional` garantiza que los cambios de **cada** transacción se aplican juntos o ninguno (atomicidad); no garantiza que la **decisión** de una transacción esté aislada de lo que hagan las demás. En Postgres, solo el nivel `SERIALIZABLE` impide el *write skew*: aborta una de las transacciones y obliga a reintentar.

Tampoco se puede delegar en una constraint de la base de datos: "al menos una fila con `role = ADMIN` por grupo" es una condición sobre un **conjunto** de filas, y no se expresa con `UNIQUE`/`CHECK`/`FOREIGN KEY`. Compáralo con `UNIQUE (group_id, user_id)`: ahí la propia base de datos impide el estado inconsistente. Cuando la regla se puede expresar como constraint, es la opción más segura; cuando no, hay que serializar el acceso (sección 5).

**Ejemplo aislado** (el caso clásico del "médico de guardia"):

```java
// Regla: siempre debe haber al menos un médico de guardia.
long deGuardia = medicoRepository.countByDeGuardia(true);  // ambas transacciones leen 2
if (deGuardia <= 1) throw new ReglaViolada();
medico.setDeGuardia(false);                                // cada una modifica un médico DISTINTO
```

**Ejemplo en el proyecto** ([`GroupMemberService.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMemberService.java)): la comprobación y la acción están separadas en el tiempo, y ese hueco es la ventana de la carrera:

```java
private void requireNotLastAdmin(Long groupId) {
    long activeAdmins = groupMemberRepository.countByGroupIdAndRoleAndStatus(groupId, GroupRole.ADMIN, MemberStatus.ACTIVE);
    if (activeAdmins <= 1) {
        throw new LastAdminException();
    }
}
// ...y más tarde, en updateRole:   target.changeRole(request.role());
```

---

## 5. Bloqueo pesimista: `SELECT ... FOR UPDATE` y `@Lock(PESSIMISTIC_WRITE)`

**Qué es.** Hay dos filosofías para protegerse de la concurrencia. La **optimista** asume que los conflictos serán raros: trabaja sin bloquear y comprueba al final si alguien más cambió los datos (en JPA, una columna `@Version`). La **pesimista** asume que el conflicto puede ocurrir y **bloquea antes de leer**: `SELECT ... FOR UPDATE` bloquea las filas devueltas hasta que acabe la transacción (con `COMMIT` o con `ROLLBACK`), y cualquier otra transacción que intente bloquear o modificar esas mismas filas **espera**. En JPA es `LockModeType.PESSIMISTIC_WRITE`; en Spring Data se pide con `@Lock` sobre un método del repositorio. La Fase 5 nombró esta opción de pasada como algo "no justificado todavía"; aquí es la primera vez que se usa.

**Para qué sirve.** Para que una secuencia "comprobar y actuar" se ejecute **de una en una** respecto a otras que tocan el mismo recurso. Crea un **punto de serialización**.

**Por qué se ha usado en este proyecto (y por qué no las alternativas).** Es la desviación respecto a la spec, que ya te expliqué y aprobaste. El bloqueo optimista no sirve aquí tal cual: compara la versión de las filas que **escribes**, y A y B escriben filas distintas, así que ninguna comparación fallaría. `SERIALIZABLE` funcionaría, pero cambia el aislamiento y obliga a escribir lógica de reintentos. El bloqueo pesimista es lo más simple: una línea. Su coste es que los cambios de rol y expulsiones **del mismo grupo** pasan a ejecutarse uno tras otro (son operaciones raras; otros grupos no se ven afectados). Las otras alternativas las descarté razonando, no las he probado.

**Cómo funciona conceptualmente.** Con el bloqueo, el mismo escenario de la sección 4 queda así:

1. La transacción 1 ejecuta `SELECT ... FOR UPDATE` sobre el grupo y consigue el bloqueo.
2. La transacción 2 ejecuta lo mismo y **se queda esperando**.
3. La transacción 1 comprueba, degrada a B y hace `COMMIT`: el bloqueo se libera.
4. La transacción 2 continúa. Sus consultas siguientes ya ven el `COMMIT` de la 1: `requireAdmin(B)` comprueba que B ya no es admin y lanza `InsufficientRoleException` → **403**.

Resultado medido con las mismas 40 iteraciones: pares de respuestas `200 + 403`, y **0 de 40** grupos sin admins.

Detalles que conviene conocer:

- **El bloqueo solo existe dentro de una transacción.** JPA exige una transacción activa para bloqueos pesimistas; por eso `updateRole` y `removeMember` son `@Transactional`.
- **Se libera tanto con `COMMIT` como con `ROLLBACK`.** `LastAdminException` es una `RuntimeException` (hereda de `ApiException`), así que provoca `ROLLBACK` y nadie se queda esperando para siempre.
- **No bloquea las lecturas normales.** En Postgres un `SELECT` sin `FOR UPDATE` no espera a nadie (MVCC): listar miembros mientras se expulsa a alguien funciona sin demora.
- **El SQL exacto depende del dialecto.** Hibernate lo traduce a `FOR UPDATE` o a su variante `FOR NO KEY UPDATE` en Postgres; para este propósito se comportan igual (dos transacciones que piden el mismo bloqueo sobre la misma fila se esperan). No he inspeccionado el SQL concreto en el log.
- **No hay riesgo de *deadlock* entre estas dos operaciones**, porque ambas toman siempre **un único** bloqueo, siempre sobre la misma fila y siempre primero. `invite` no bloquea: añadir un `MEMBER` no puede dejar un grupo sin admins.

**Ejemplo aislado:**

```java
public interface CuentaRepository extends JpaRepository<Cuenta, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)                    // -> SELECT ... FOR UPDATE
    @Query("SELECT c FROM Cuenta c WHERE c.id = :id")
    Optional<Cuenta> findByIdForUpdate(@Param("id") Long id);
}

@Transactional                                                // el bloqueo dura lo que dure la transacción
public void retirar(Long cuentaId, BigDecimal importe) {
    cuentaRepository.findByIdForUpdate(cuentaId);             // otros retiros de esta cuenta esperan aquí
    // ...comprobar saldo y modificar...
}
```

**Ejemplo en el proyecto** ([`GroupRepository.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupRepository.java)):

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("SELECT g FROM Group g WHERE g.id = :id")
Optional<Group> findByIdForUpdate(@Param("id") Long id);
```

Está declarado como método **aparte** y con un nombre explícito, en lugar de modificar `findById`: así el bloqueo es una decisión visible en cada sitio donde se usa y no cambia el comportamiento de las demás lecturas del grupo.

---

## 6. Qué fila bloquear y en qué orden: "bloquear primero, autorizar después"

**Qué es.** Usar un bloqueo bien exige dos decisiones: **qué fila** y **en qué momento** de la transacción.

**Qué fila.** Una que **todas** las transacciones en competencia tengan en común. Aquí es la fila del **grupo**. Bloquear las filas de los miembros afectados no serviría: A tocaría la de B y B la de A, es decir, no compartirían ningún bloqueo (y además podrían bloquearse mutuamente, un *deadlock*).

**Cuándo.** Tiene que ser lo **primero** que hace la transacción, antes de cualquier lectura que alimente la decisión.

**Por qué importa el orden.** Con `READ_COMMITTED`, cada sentencia ve lo confirmado hasta el instante en que empieza. Si la transacción 2 hace una lectura **antes** de esperar al bloqueo, esa lectura queda caducada cuando el bloqueo por fin se concede. Tomando el bloqueo primero, todo lo que se lee después ocurre *después* de la espera y ve el `COMMIT` de la transacción anterior. En concreto, poner el bloqueo después de `requireAdmin` dejaría que un admin recién degradado por otra transacción siga actuando como admin con datos caducados. (Además, Hibernate no refresca una entidad ya cargada en la transacción aunque una consulta posterior devuelva su fila actualizada, así que ni siquiera conviene haber cargado entidades de miembros antes del bloqueo; aquí no ocurre.)

**Un detalle de seguridad: el resultado del bloqueo se descarta a propósito.** `lockGroup` no comprueba si el `Optional` devuelto está vacío. Si lo comprobara y lanzara un 404 para un grupo inexistente, cualquiera podría descubrir qué ids de grupo existen (los que dan 403 existen, los que dan 404 no). Ignorando el resultado, un grupo inexistente cae en `requireAdmin` y recibe el mismo 403 que quien no es miembro. Es el mismo criterio que ya seguía `invite` desde la Fase 2 (autorizar **antes** de buscar el recurso); aquí se mantiene de forma consciente.

**Ejemplo aislado:**

```java
@Transactional
public void transferir(Long cuentaId, ...) {
    cuentaRepository.findByIdForUpdate(cuentaId);   // 1º: bloquear (punto común)
    requirePermiso(cuentaId, usuarioId);            // 2º: leer y autorizar con datos ya frescos
    // ...3º: actuar...
}
```

**Ejemplo en el proyecto** ([`GroupMemberService.java`](src/main/java/com/sharebox/sharebox_api/modules/groups/GroupMemberService.java)):

```java
@Transactional
public GroupMemberDto updateRole(Long groupId, Long targetUserId, UpdateRoleRequest request, Long currentUserId) {
    lockGroup(groupId);                                         // primero
    groupAuthorizationService.requireAdmin(groupId, currentUserId);
    // ...
}

private void lockGroup(Long groupId) {
    groupRepository.findByIdForUpdate(groupId);                 // resultado descartado a propósito
}
```

---

## 7. Mockito `InOrder`: verificar el **orden** de las llamadas

**Qué es.** `verify(mock).metodo()` solo comprueba que una llamada **ocurrió**, no **cuándo**. `InOrder` comprueba el orden **relativo** entre varias llamadas, incluso entre mocks distintos.

**Para qué sirve.** Para los casos en los que el orden forma parte del contrato. Aquí, "bloquear antes de comprobar permisos" (sección 6): sin `InOrder`, un test podría dar por bueno un código que bloquea al final.

**Por qué se ha usado en este proyecto.** El orden del bloqueo es una regla que un refactor futuro podría romper sin que ningún otro test lo note, porque con mocks las dos órdenes devuelven lo mismo.

**Cómo funciona conceptualmente.** `inOrder(m1, m2)` crea un verificador que tiene en cuenta solo las llamadas a esos mocks. Cada `order.verify(...)` exige que esa llamada ocurra **después** de la anterior ya verificada; las llamadas intermedias a otros métodos se ignoran.

**Qué NO demuestra.** Este test no prueba que el bloqueo funcione: si alguien quitara la anotación `@Lock` del repositorio, el test seguiría pasando, porque el mock no ejecuta SQL. Protege la **convención de orden**; el **efecto** real solo se puede comprobar contra una base de datos con peticiones concurrentes (sección 8). Un test unitario con mocks no puede observar la concurrencia.

**Ejemplo aislado:**

```java
InOrder order = inOrder(auditoria, correo);

servicio.registrar(usuario);

order.verify(auditoria).guardar(usuario);          // primero
order.verify(correo).enviarBienvenida(usuario);    // después
```

**Ejemplo en el proyecto** ([`GroupMemberServiceTest.java`](src/test/java/com/sharebox/sharebox_api/modules/groups/GroupMemberServiceTest.java)):

```java
@Test
void updateRole_bloqueaLaFilaDelGrupoANTESDeComprobarPermisos() {
    // ...preparación...
    groupMemberService.updateRole(10L, 2L, new UpdateRoleRequest(GroupRole.ADMIN), 1L);

    InOrder order = inOrder(groupRepository, groupAuthorizationService);
    order.verify(groupRepository).findByIdForUpdate(10L);
    order.verify(groupAuthorizationService).requireAdmin(10L, 1L);
}
```

---

## 8. Probar una condición de carrera: concurrencia real, repetición y experimento de control

**Qué es.** Un fallo de concurrencia depende del *timing*: una sola ejecución puede pasar por pura suerte. Para comprobarlo de verdad hacen falta tres ingredientes: **concurrencia real** (dos peticiones lanzadas a la vez contra la aplicación y Postgres reales), **repetición** (muchas iteraciones, contando los resultados) y un **experimento de control** (desactivar adrede la protección y comprobar que la prueba *sí* detecta el fallo).

**Para qué sirve.** Un test que nunca ha fallado no demuestra nada: tal vez el código es correcto, o tal vez el test es incapaz de ver el problema. El control convierte "no falla" en "no falla *y sabemos que podría*".

**Por qué se ha hecho así en este proyecto.** La spec decía que `@Transactional` bastaba, y mi razonamiento decía que no. En lugar de fiarnos de ninguno de los dos, lo medimos:

| Variante | Grupos sin ningún admin | Pares de respuestas |
|---|---|---|
| Sin bloqueo (línea desactivada temporalmente) | 4 de 40 | `200 + 200` en los casos con fallo |
| Con bloqueo (`findByIdForUpdate` primero) | 0 de 40 | `200 + 403` |

Hay que ser honestos con lo que esto prueba: **0 de 40 no es una demostración matemática** (podríamos haber tenido suerte). Lo que demuestra la corrección es el mecanismo (secciones 5 y 6); la medición confirma que el comportamiento observado coincide con el razonado, y el 4 de 40 sin bloqueo prueba que la prueba es capaz de ver el fallo. Después del experimento restauré la línea del bloqueo y comprobé con `cmp` y `grep` que el código quedaba idéntico y sin marcas temporales.

**Cómo funciona conceptualmente.** En un script de shell, `comando &` lanza cada petición en segundo plano y `wait` espera a que terminen las dos, de modo que salen casi a la vez. Cada iteración crea un grupo nuevo con dos admins, así las iteraciones son independientes. Al final se cuentan los admins que quedan y se tabula el par de códigos HTTP: `200 + 200` es el resultado peligroso; `200 + 403` es la serialización correcta.

Este script **no forma parte del repositorio** (lo mantuve en una carpeta temporal de la sesión), así que aquí va solo el fragmento esencial. En el repo la parte que sí queda es el test con `InOrder` de la sección 7.

**Ejemplo aislado** — la versión "dentro de JUnit" del mismo experimento, con hilos. Necesitaría una base de datos real, es decir, un test de integración (el proyecto aún no los tiene; decidirlo queda para más adelante):

```java
ExecutorService pool = Executors.newFixedThreadPool(2);
CountDownLatch salida = new CountDownLatch(1);

Future<?> a = pool.submit(() -> { salida.await(); servicio.degradar(adminA, adminB); return null; });
Future<?> b = pool.submit(() -> { salida.await(); servicio.degradar(adminB, adminA); return null; });

salida.countDown();   // las dos tareas arrancan a la vez
// ...esperar a que acaben y comprobar cuántos admins quedan; repetir N veces...
```

**Ejemplo en el proyecto** (script de la sesión, fuera del repo; es el núcleo de cada iteración):

```bash
code $A PATCH /api/groups/$G/members/$BID '{"role":"MEMBER"}' > r1.txt &   # A degrada a B
code $B PATCH /api/groups/$G/members/$AID '{"role":"MEMBER"}' > r2.txt &   # B degrada a A
wait                                                                        # esperar a las dos
admins=$(curl -s "$BASE/api/groups/$G/members" -H "Authorization: Bearer $A" \
          | grep -o '"role":"ADMIN"' | wc -l)                               # ¿cuántos admins quedan?
```

---

## Resumen de conceptos nuevos

1. *Soft delete* (borrado lógico) frente a borrado físico: conservar la fila cambiando un estado, y por qué eso traslada a cada consulta la responsabilidad de filtrar por estado.
2. Reactivar la fila en vez de insertar otra: cómo una constraint `UNIQUE` sobre la identidad obliga, junto con el *soft delete*, a distinguir tres situaciones (no existe / activa / eliminada) y a decidir qué se conserva y qué se reinicia.
3. Invariantes de datos (`total_score` = suma de estrellas recibidas) y accesores "con filtro de estado" frente a "sin filtro": el código que mantiene una invariante no debe depender de filtros pensados para el control de acceso.
4. Condición de carrera "comprobar y actuar" (*write skew*): dos transacciones que comprueban una regla sobre un conjunto de filas y luego modifican filas distintas rompen la regla sin que la base de datos detecte conflicto; y por qué `@Transactional` y las constraints simples no la evitan.
5. Bloqueo pesimista (`SELECT ... FOR UPDATE`, `@Lock(PESSIMISTIC_WRITE)`): cómo crea un punto de serialización, cuánto dura, qué bloquea y qué no, y frente a qué alternativas se eligió.
6. Elegir qué fila bloquear (una común a todas las transacciones en competencia) y el orden dentro de la transacción (bloquear primero, autorizar después), incluido por qué el resultado del bloqueo se descarta para no revelar qué grupos existen.
7. Mockito `InOrder`: verificar el orden relativo de llamadas, y sus límites (protege una convención, no prueba un bloqueo real).
8. Probar una condición de carrera: concurrencia real, repetición y experimento de control, con honestidad sobre lo que una medición (0 de 40) prueba y lo que no.
