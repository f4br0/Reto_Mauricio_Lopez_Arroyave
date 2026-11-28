# Registro de decisiones — DS-BE-20261119-g0ev
Inicio: 11:05 · Fin de la Parte 1: 12:40 · Fin: pendiente (Partes 2 y 3 sin iniciar)

## Supuestos
| # | Supuesto | Por qué lo asumí | Qué cambiaría si es falso |
|---|---|---|---|
| S-01 | Una transferencia a otra entidad (≠ 1001) queda `EN_PROCESO` con el débito ya aplicado; la confirmación con RIPI es de la Parte 2. | La sección 4.2 (S2) pide `EN_PROCESO` y RIPI no existe aún. | Habría que debitar solo al confirmar, o reservar fondos. |
| S-02 | Un traslado entre cuentas del mismo titular no paga GMF ni suma a los débitos gravables del mes. | Es el criterio del escenario S1 (GMF 0 con cuenta exenta y también el cálculo del acumulado). | Se cobraría GMF en toda transferencia y se acumularía siempre. |
| S-03 | La exención de GMF aplica solo a cuentas AHORROS marcadas exentas y hasta 350 UVT por mes (UVT 52.374 → tope 18.330.900). | Regla del enunciado; S2 cuadra con ella (excedente 269.100 → GMF 1.076). | Cambia `Cuenta.aplicaExencionGmf` y `GmfCalculator`. |
| S-04 | Destino inexistente, CERRADO o igual al origen → `DESTINO_INVALIDO`; origen no ACTIVA → `CUENTA_NO_OPERABLE`; valor fuera de 1–20.000.000 → `VALOR_INVALIDO`. | El enunciado no distingue "no existe" de "cerrada"; no revelo cuáles cuentas existen. | Códigos de rechazo adicionales. |
| S-05 | Los rechazos de negocio se guardan como `RECHAZADA` y se devuelven con 422 y el cuerpo de la transferencia. | El canal reintenta con la misma `Idempotency-Key`: debe recibir el mismo rechazo, no reevaluar. | Devolver Problem Details sin persistir. |
| S-06 | El cliente autenticado es el `sub` del JWT y es dueño de sus cuentas por el campo `cliente`. | Sección 6 pide JWT; no hay tabla de usuarios. | Un claim distinto o una consulta de permisos. |
| S-07 | Las fechas de `desde`/`hasta` son días de Colombia inclusivos, máximo 31 días por consulta. | Evita el recaudo de medianoche (filas 12/13 del log) en el día equivocado y el escaneo masivo del incidente. | Parametrizar `app.extracto.dias-maximos`. |

## Decisiones
### D-01 Java 21 + Spring Boot 3.5
- **Tema:** stack
- **Contexto:** hay que elegir lenguaje y framework para el servicio.
- **Alternativas consideradas:** Node/NestJS (rápido de escribir, tipado más débil para dinero); Java 17 (LTS anterior, sin ventaja aquí); Java 21 (LTS vigente, records, switch con patrones).
- **Decisión:** Java 21 con Spring Boot.
- **Por qué:** el equipo lo decidió; records para el dominio inmutable y seguridad/validación maduras.
- **Consecuencias y trade-offs:** más verboso; la máquina tenía Java 11 por defecto, por eso se documenta `JAVA_HOME`.
- **Dónde se ve:** `build.gradle.kts`.

### D-02 Gradle con wrapper
- **Tema:** stack
- **Contexto:** debe ejecutarse y probarse con un solo comando sin instalar nada más.
- **Alternativas consideradas:** Maven (también válido, XML más largo); Gradle Kotlin DSL (menos texto, wrapper reproducible).
- **Decisión:** Gradle 8.14 con `gradlew`.
- **Por qué:** `.\gradlew.bat test` y `.\gradlew.bat bootRun` bastan.
- **Consecuencias y trade-offs:** primera ejecución descarga dependencias.
- **Dónde se ve:** `build.gradle.kts`, `gradlew.bat`.

### D-03 WebFlux + R2DBC de punta a punta (en lugar de MVC + JPA)
- **Tema:** arquitectura
- **Contexto:** el incidente del 31/10 fue agotamiento de pool y de hilos con consultas largas; el servicio debe mantener p95 ≤ 1,5 s en POST.
- **Alternativas consideradas:** (a) MVC + JPA (bloqueante, simple, ya implementado primero); (b) WebFlux con JPA en `boundedElastic` (cambio pequeño, pero cada consulta ocupa un hilo del pool elástico: ahorro parcial); (c) WebFlux + R2DBC (sin hilos bloqueados esperando la BD).
- **Decisión:** (c), por indicación expresa del responsable.
- **Por qué:** no bloquea hilos mientras espera la base ni los bloqueos de fila, que es el modo de fallo del incidente.
- **Consecuencias y trade-offs:** se pierde el ORM: SQL escrito a mano con `DatabaseClient`, mapeo manual y transacciones reactivas (`TransactionalOperator`). Se reescribieron puertos de salida, servicios y adaptadores; el dominio no cambió gracias a la arquitectura hexagonal. El cifrado AES-GCM es CPU corto y se ejecuta en línea.
- **Dónde se ve:** `application/port`, `application/service`, `infrastructure/adapter/out/persistence`.

### D-04 H2 en memoria por practicidad (PostgreSQL es lo ideal por rendimiento)
- **Tema:** datos
- **Contexto:** hay que persistir 3 entidades (cuenta, movimiento, transferencia) con bloqueos de fila, índices y unicidad. El enunciado admite almacén "relacional o documental".
- **Alternativas consideradas:** PostgreSQL (mejor concurrencia MVCC, planificador, índices parciales, réplicas de lectura: lo ideal para producción, pero exige instalar y levantar un servidor); H2 en memoria (cero instalación, mismo SQL básico, se reinicia con la app); documental (MongoDB: modela bien el extracto, pero las transferencias necesitan atomicidad multi-documento y bloqueo del saldo).
- **Decisión:** H2 en memoria con driver R2DBC, por practicidad para que el evaluador ejecute con un comando. PostgreSQL es la opción ideal por rendimiento y sería el destino en producción; el cambio se limita al driver y a la URL, más ajustar `NEXT VALUE FOR`/`FOR UPDATE`, que PostgreSQL también soporta.
- **Consecuencias y trade-offs:** los datos se pierden al reiniciar; H2 serializa más y no representa el rendimiento real; las mediciones de la Parte 3 deben leerse con esa reserva. Una proyección documental o un modelo CQRS para lectura del extracto queda como evolución.
- **Dónde se ve:** `application.yml`, `schema.sql`, `data.sql`.

### D-05 Arquitectura hexagonal
- **Tema:** arquitectura
- **Contexto:** el dominio debe poder probarse sin base de datos y cambiar de persistencia sin reescribir reglas.
- **Alternativas consideradas:** capas clásicas controller-service-repository (menos archivos, el servicio queda acoplado a la tecnología); hexagonal con puertos (más archivos, aislamiento).
- **Decisión:** hexagonal: `domain` (sin Spring), `application` (casos de uso con puertos), `infrastructure` (adaptadores).
- **Por qué:** el cambio a WebFlux/R2DBC (D-03) no tocó el dominio y las pruebas unitarias usan puertos en memoria.
- **Consecuencias y trade-offs:** más interfaces; los puertos devuelven `Mono` (la capa de aplicación conoce Reactor).
- **Dónde se ve:** `src/main/java/com/altavista/transferencias/*`, `infrastructure/config/ApplicationConfig`.

### D-06 Autenticación JWT HS256 con secreto por variable de entorno
- **Tema:** seguridad
- **Contexto:** la sección 6 exige que cada cliente vea solo lo suyo.
- **Alternativas consideradas:** API key (no identifica cliente); OAuth2 con proveedor externo (fuera de alcance y sin conexión externa); JWT HS256 validado localmente.
- **Decisión:** Spring Security resource server reactivo, HS256, `JWT_SECRET` ≥ 32 bytes, `sub` obligatorio, sin sesión ni CSRF.
- **Por qué:** funciona sin servicios externos y el `sub` da la identidad para autorizar por cuenta.
- **Consecuencias y trade-offs:** secreto compartido (HS256) en lugar de clave asimétrica; sin rotación. Hay valor por defecto solo en `bootRun`/`test`.
- **Dónde se ve:** `infrastructure/config/SecurityConfig`, `scripts/token.ps1`.

### D-07 Datos sensibles: documento cifrado y cuentas enmascaradas
- **Tema:** seguridad
- **Contexto:** logs y errores solo pueden llevar los últimos 4 dígitos; el documento del beneficiario va cifrado.
- **Alternativas consideradas:** hash del documento (no permite recuperarlo ni comparar con claridad); cifrado de columna en la BD (depende del motor); AES-256-GCM en la aplicación con IV aleatorio.
- **Decisión:** AES-256-GCM con clave en `DOCUMENT_ENCRYPTION_KEY`; `Enmascarar.ultimos4` en todos los mensajes; las respuestas no exponen cuentas, documentos ni cliente.
- **Por qué:** funciona con cualquier base y cumple el requisito.
- **Consecuencias y trade-offs:** comparar para idempotencia exige descifrar; sin rotación de claves ni KMS (se documentaría).
- **Dónde se ve:** `CifradorAesGcm`, `Enmascarar`, `ApiExceptionHandler`.

### D-08 Identificadores: UUID para transferencias, secuencia para movimientos
- **Tema:** datos
- **Contexto:** la transferencia se consulta por id desde fuera; el movimiento necesita orden estable.
- **Alternativas consideradas:** UUID para todo (no ordena); secuencia para todo (expone el volumen y es adivinable); mixto.
- **Decisión:** UUID v4 en transferencias; `movimiento_seq` que empieza en 100 (1–14 reservados para la carga inicial).
- **Por qué:** id impredecible hacia fuera y ordenable por (fecha_hora, id) en el extracto.
- **Consecuencias y trade-offs:** la secuencia puede dejar huecos si se revierte una transacción.
- **Dónde se ve:** `schema.sql`, `MovimientoR2dbcAdapter`.

### D-09 Idempotencia en la propia tabla `transferencia`
- **Tema:** patrón
- **Contexto:** el canal reintenta a los 8 s con la misma `Idempotency-Key`; el enunciado fija 3 entidades.
- **Alternativas consideradas:** tabla aparte de claves (cuarta entidad, fuera de lo pedido); caché en memoria (se pierde al reiniciar y entre instancias); columna única en `transferencia`.
- **Decisión:** `idempotency_key UUID UNIQUE`; mismo cuerpo → mismo resultado con `Idempotent-Replayed: true`; otro cuerpo → 409. Una carrera que viole la unicidad se reintenta y ve la fila previa.
- **Por qué:** la garantía la da la base, no la memoria.
- **Consecuencias y trade-offs:** comparar el documento exige descifrarlo (D-07); no hay expiración de claves.
- **Dónde se ve:** `TransferenciaService.procesar`, `schema.sql`, `EjecutorTransaccionalR2dbc`.

### D-10 Concurrencia: bloqueo de la cuenta origen + crédito atómico al destino, con reintento ante deadlock
- **Tema:** datos
- **Contexto:** un cliente opera desde varios canales; el saldo nunca puede quedar negativo ni duplicarse un débito.
- **Alternativas consideradas:** bloqueo optimista con versión (reintentos frecuentes en cuentas calientes); bloqueo de las dos cuentas en orden determinista (sin deadlocks, más lecturas); `SELECT … FOR UPDATE` en el origen y `UPDATE saldo = saldo + :v` atómico en el destino.
- **Decisión:** la última. Corrección a mi análisis inicial: esta opción SÍ puede producir deadlock en A→B y B→A simultáneas, por lo que la transacción se reintenta (hasta 4 veces con backoff corto) ante `TransientDataAccessException` y `DataIntegrityViolationException`.
- **Por qué:** serializa al titular sin bloquear al destinatario más de lo necesario.
- **Consecuencias y trade-offs:** el reintento añade latencia bajo contención; un bloqueo en cuentas muy calientes (recaudo) puede formar cola.
- **Dónde se ve:** `CuentaR2dbcAdapter`, `EjecutorTransaccionalR2dbc`, pruebas de concurrencia y cruce A↔B.

### D-11 Dinero como `long` y GMF con aritmética exacta
- **Tema:** diseño
- **Contexto:** pesos colombianos enteros; máximo 20.000.000 por operación.
- **Alternativas consideradas:** `BigDecimal` (innecesario sin centavos); `double` (inaceptable); `long` con `Math.*Exact`.
- **Decisión:** `long`; GMF = (base × 4 + 500) / 1000 (4 por mil con redondeo al peso); `Math.addExact` para fallar ante desbordamiento.
- **Por qué:** el máximo es 20 M × 4, muy lejos de `Long.MAX_VALUE`.
- **Consecuencias y trade-offs:** si hubiera centavos o multimoneda habría que migrar.
- **Dónde se ve:** `GmfCalculator`, `GmfCalculatorTest`.

### D-12 Tiempo en UTC con milisegundos y conversión a Colombia en los bordes
- **Tema:** diseño
- **Contexto:** el log mostró filas con el mismo minuto y cruces de medianoche; `fecha_hora` sin milisegundos no ordena.
- **Alternativas consideradas:** guardar hora local (ambiguo); `LocalDateTime` (sin zona); `Instant` UTC.
- **Decisión:** `TIMESTAMP(3) WITH TIME ZONE` con `Instant` truncado a milisegundos; la salida usa `yyyy-MM-dd'T'HH:mm:ss.SSS-05:00` y el rango del extracto se calcula con `America/Bogota`.
- **Por qué:** el recaudo de 23:59 y 00:01 cae en su día de Colombia; el orden (fecha_hora, id) es estable.
- **Consecuencias y trade-offs:** hay que convertir siempre al presentar.
- **Dónde se ve:** `ExtractoService`, `MovimientoResponse`, `schema.sql`.

### D-13 Extracto con paginación por cursor (keyset) e índice compuesto
- **Tema:** rendimiento
- **Contexto:** el incidente fue consultas sin paginar sobre 287 K filas con un índice solo en `fecha`; se pide p95 ≤ 800 ms.
- **Alternativas consideradas:** OFFSET/LIMIT (costo creciente y filas repetidas si hay escrituras); caché (solo útil para rangos cerrados); keyset sobre (fecha_hora, id).
- **Decisión:** keyset con cursor opaco, índice `(cuenta, fecha_hora, id)`, límite máximo 500, rango máximo 31 días, cuenta obligatoria, cursor en el header `X-Siguiente-Cursor` para no cambiar el contrato del cuerpo.
- **Por qué:** cada consulta toca solo las filas de una cuenta en un rango acotado, con costo constante por página.
- **Consecuencias y trade-offs:** no hay salto a página N ni total; se pide una fila extra para detectar la siguiente página sin `COUNT`.
- **Dónde se ve:** `MovimientoR2dbcAdapter.extracto`, `schema.sql`, `ExtractoServiceTest`.

### D-14 Errores como Problem Details y mensajes sin datos sensibles
- **Tema:** diseño
- **Contexto:** contrato de error uniforme sin filtrar números completos ni documentos.
- **Alternativas consideradas:** JSON propio (obliga a documentarlo); stack traces por defecto (filtran datos); RFC 7807.
- **Decisión:** `ProblemDetail` con 400/403/404/409/500; el 422 de rechazo de negocio devuelve la transferencia (S-05). Una prueba detectó que el campo `instance` repetía la ruta con la cuenta completa: ahora es `about:blank` en todos los errores.
- **Por qué:** el estándar facilita a los canales interpretar errores; cerrar la fuga cumple la regla de últimos 4 dígitos.
- **Consecuencias y trade-offs:** se pierde la ruta en el error; el `traceId` iría en la Parte 2 con el log.
- **Dónde se ve:** `ApiExceptionHandler`, prueba `cuentaAjenaRespondeForbidden…`.

### D-15 Referencia de transferencia de 20 caracteres alfanuméricos
- **Tema:** diseño
- **Contexto:** RIPI acepta referencias de 1 a 20 alfanuméricos; los ejemplos tienen forma `TRF-000231`.
- **Alternativas consideradas:** consecutivo `TRF-000231` (requiere secuencia y revela volumen); UUID completo (36 caracteres, no cabe); `TRF` + 17 hex del UUID.
- **Decisión:** `TRF` + 17 caracteres hexadecimales en mayúscula; el mismo valor referencia los movimientos de la operación (transferencia, GMF y crédito).
- **Por qué:** cabe en RIPI y no se repite en la práctica.
- **Consecuencias y trade-offs:** el formato difiere del consecutivo de la carga inicial.
- **Dónde se ve:** `TransferenciaService.referencia`.

### D-16 Caché solo para rangos cerrados, aplazada a la Parte 3
- **Tema:** rendimiento
- **Contexto:** idea del responsable: caché invalidada con cada transacción, solo para consultas.
- **Alternativas consideradas:** caché del extracto completo con invalidación por transacción (se invalida constantemente en cuentas activas y el mes en curso nunca se estabiliza); sin caché; caché de rangos ya cerrados (inmutables).
- **Decisión:** no incluir caché en la Parte 1; si hace falta, solo rangos cerrados (meses pasados). Las transferencias leen siempre la base.
- **Por qué:** el problema raíz era el acceso sin paginar ni índice, que D-13 corrige; la caché añadiría invalidación sin resolver el origen.
- **Consecuencias y trade-offs:** cada consulta pasa por la base.
- **Dónde se ve:** esta entrada; se retomará en `INCIDENTE.md`/`RIESGOS.md`.

### D-17 Esquema: `exenta_gmf` booleano y fecha con milisegundos
- **Tema:** datos
- **Contexto:** comentarios del responsable sobre el modelo del enunciado.
- **Alternativas consideradas:** `'S'/'N'` o 0/1 (ambiguos); `TIMESTAMP` al minuto (como el log).
- **Decisión:** `BOOLEAN` para `exenta_gmf` y `TIMESTAMP(3)` para fechas.
- **Por qué:** tipo explícito y orden estable.
- **Consecuencias y trade-offs:** desvío menor del modelo literal, justificado.
- **Dónde se ve:** `schema.sql`.

### D-18 Pruebas: unitarias con puertos en memoria e integración contra la API real
- **Tema:** pruebas
- **Contexto:** se exige un comando único; el riesgo principal es la concurrencia sobre dinero.
- **Alternativas consideradas:** solo unitarias con mocks (no prueban bloqueos ni SQL); Testcontainers/PostgreSQL (necesita Docker); H2 R2DBC con `@SpringBootTest`.
- **Decisión:** 27 pruebas unitarias del dominio y los servicios con fakes, y 14 de integración con WebTestClient, JWT reales y R2DBC/H2, incluyendo concurrencia, carrera de idempotencia y cruce A↔B.
- **Por qué:** cubren los escenarios S1–S3 de punta a punta y los riesgos de dinero.
- **Consecuencias y trade-offs:** H2 no replica el comportamiento de bloqueos de PostgreSQL; sin prueba de carga todavía (Parte 3).
- **Dónde se ve:** `src/test`.

### D-19 Integración RIPI asíncrona con outbox
- **Decisión:** el POST responde 202 EN_PROCESO; el débito y el encolado en `orden_ripi` van en la misma transacción. Un despachador en segundo plano envía a RIPI (entrega al-menos-una-vez).
- **Alternativa descartada:** llamar a RIPI dentro del POST (latencia p99 de 6,5 s y riesgo de perder el estado si el proceso cae).

### D-20 Misma referencia en cada reenvío; el timeout nunca revierte
- RIPI responde 409 con el resultado original ante una referencia repetida, así que reenviar es seguro. Por eso no se usa `GET /ordenes/{ref}` (da 404 hasta 15 s).
- 201 y 409 son definitivos; 5xx, timeout o cuerpo inválido consumen reintentos.

### D-21 Resiliencia
- Timeout de 10 s, hasta 5 reintentos con backoff exponencial (base 2 s); agotados, queda EN_PROCESO (`AGOTADA`) para revisión manual.
- Circuit breaker Resilience4j; 503 o circuito abierto es reintentable y no consume reintentos.

### D-22 Reverso
- Si RIPI rechaza: se devuelven valor y GMF (movimientos CREDITO/REVERSO), se restaura saldo y acumulado gravable, la transferencia pasa a REVERSADA.

### D-23 Mock solo en pruebas
- MockWebServer en pruebas (contrato e integración). `bootRun` apunta a `RIPI_BASE_URL` (por defecto `localhost:9090`, sin RIPI): las órdenes externas agotan reintentos.
- El documento se descifra solo al armar la orden, va por HTTPS y nunca se registra.

## Lo que dejé fuera y por qué
- Parte 3 (INCIDENTE.md, RIESGOS.md, GUIA-EXTENSION.md y medición de carga) no se alcanzó por tiempo.
- Reintentos agotados no tienen reproceso automático ni alerta.
- Mock de RIPI, reintentos, circuit breaker, trazabilidad y prueba de contrato: Parte 2.
- INCIDENTE.md, RIESGOS.md, GUIA-EXTENSION.md y la medición de rendimiento: Parte 3.
- Rotación de claves/JWT, KMS, rate limit, auditoría y exportes asíncronos: fuera del alcance de la Parte 1.
- Reversos (`REVERSADA`): el estado existe, sin flujo que lo use.

## Si tuviera más tiempo
- PostgreSQL con Testcontainers y la misma batería de pruebas.
- Medir el POST y el extracto bajo la carga de la sección 6 y ajustar el pool de conexiones.
- Réplica de lectura o proyección para el extracto y caché de rangos cerrados.
- Clave JWT asimétrica con rotación y clave de cifrado en un KMS.
