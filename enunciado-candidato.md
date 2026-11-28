# Prueba técnica — Desarrollador de Software (back-end) — DS-BE-20261119-g0ev

## 1. Antes de empezar

- Tienes 120 minutos desde que abres este documento. Registra en DECISIONES.md la hora de inicio, la hora en que terminaste la Parte 1 y la hora de fin.
- Lee todo el enunciado antes de empezar. Las tres partes son obligatorias.
- Tiempo sugerido: Parte 1 30 min · Parte 2 25 min · Parte 3 20 min · DECISIONES.md 12 min.
- Si el tiempo no alcanza, trabaja en este orden: Parte 1, Parte 2, Parte 3. Entrega lo que tengas y explica en DECISIONES.md qué faltó y cómo lo resolverías.
- No se espera: interfaz gráfica; despliegue en la nube; integración con proveedores reales de autenticación; más endpoints, pantallas o entidades de los indicados.
- Si algo es ambiguo, no preguntes: decide, documenta el supuesto en DECISIONES.md y sigue.
- Se valora la solución más adecuada para el contexto descrito: rendimiento, seguridad, mantenibilidad y buenas prácticas. Que funcione no basta.

## 2. Contexto de negocio

La Cooperativa Financiera Altavista (entidad ficticia, código 1001) atiende 1,2 millones de cuentas. Reemplazará su monolito y encargó a IAS el nuevo servicio de transferencias, que atiende la app móvil y la banca web y se conecta con RIPI, la red interbancaria, para enviar dinero a otras entidades. El 31 de octubre, el servicio de extractos actual dejó a los clientes sin ver sus movimientos más de una hora; el nuevo servicio también expondrá el extracto y no debe repetir esa falla.

## 3. Objetivo

Construir el primer corte: transferencias internas y a otras entidades, estado de la transferencia y extracto, cumpliendo el dominio y la sección 6, sin pagos duplicados en RIPI y extensible por el equipo.

## 4. Datos iniciales y glosario

Estos son los únicos insumos de la prueba. No necesitas buscar información externa.

### 4.1 Datos de ejemplo

Cuentas (6 filas). Saldos en pesos enteros. La columna debitos_gravables_mes es el acumulado de débitos gravados con GMF en noviembre de 2026, antes de cualquier operación de esta prueba.

| numero | cliente | tipo | estado | saldo | exenta_gmf | debitos_gravables_mes |
|---|---|---|---|---|---|---|
| 1001-0001-23 | C-501 | AHORROS | ACTIVA | 2450000 | SI | 3200000 |
| 1001-0002-41 | C-501 | CORRIENTE | ACTIVA | 15800000 | NO | 9400000 |
| 1001-0003-87 | C-502 | AHORROS | ACTIVA | 18900000 | SI | 18100000 |
| 1001-0004-15 | C-503 | AHORROS | INACTIVA | 120000 | NO | 0 |
| 1001-0005-62 | C-504 | RECAUDO | ACTIVA | 742300000 | NO | 0 |
| 1001-0006-08 | C-505 | AHORROS | CERRADA | 0 | NO | 0 |

Movimientos (14 filas). Fecha y hora de Colombia.

| id | cuenta | fecha_hora | tipo | concepto | valor | referencia |
|---|---|---|---|---|---|---|
| 1 | 1001-0001-23 | 2026-11-02 08:14 | CREDITO | ABONO_NOMINA | 4200000 | NOM-77120 |
| 2 | 1001-0001-23 | 2026-11-05 19:40 | DEBITO | TRANSFERENCIA | 1800000 | TRF-000231 |
| 3 | 1001-0001-23 | 2026-11-12 12:02 | DEBITO | TRANSFERENCIA | 1400000 | TRF-000387 |
| 4 | 1001-0002-41 | 2026-11-03 10:21 | DEBITO | TRANSFERENCIA | 9400000 | TRF-000254 |
| 5 | 1001-0002-41 | 2026-11-03 10:21 | DEBITO | GMF | 37600 | TRF-000254 |
| 6 | 1001-0002-41 | 2026-11-15 16:47 | CREDITO | CONSIGNACION | 5000000 | CON-31877 |
| 7 | 1001-0003-87 | 2026-11-01 09:05 | DEBITO | TRANSFERENCIA | 18100000 | TRF-000198 |
| 8 | 1001-0003-87 | 2026-11-10 11:30 | CREDITO | ABONO_NOMINA | 9800000 | NOM-77560 |
| 9 | 1001-0004-15 | 2025-09-30 18:00 | CREDITO | INTERESES | 312 | INT-202509 |
| 10 | 1001-0005-62 | 2026-11-18 23:58 | CREDITO | RECAUDO | 89000 | REC-9918231 |
| 11 | 1001-0005-62 | 2026-11-18 23:58 | CREDITO | RECAUDO | 145500 | REC-9918232 |
| 12 | 1001-0005-62 | 2026-11-18 23:59 | CREDITO | RECAUDO | 62300 | REC-9918233 |
| 13 | 1001-0005-62 | 2026-11-19 00:01 | CREDITO | RECAUDO | 230000 | REC-9918234 |
| 14 | 1001-0006-08 | 2026-06-30 15:12 | DEBITO | CANCELACION | 51200 | CAN-00412 |

La cuenta 1001-0005-62 es una de las cuentas de recaudo descritas en la sección 6; en producción registró 287.431 movimientos en octubre de 2026.

Registro del incidente del 31 de octubre de 2026 en el servicio de extractos actual (40 líneas, usado en la Parte 3). Los números de cuenta aparecen enmascarados con sus últimos 4 dígitos.

```text
2026-10-31T17:55:04-05:00 INFO   deploy       extractos v3.8.2 desplegado cambios="actualiza libreria de logging"
2026-10-31T17:58:00-05:00 INFO   bd           estadisticas tabla=movimientos filas=181.4M indices=[pk_movimientos(id), idx_mov_fecha(fecha)]
2026-10-31T18:00:00-05:00 METRIC extractos    rps=118 p95_ms=610 p99_ms=1450 errores_5xx=0.0%
2026-10-31T18:00:00-05:00 METRIC bd           cpu=38% conexiones_activas=21/50 lecturas_logicas_s=1.9M
2026-10-31T18:03:12-05:00 INFO   extractos    GET /cuentas/XXXX0241/movimientos desde=2026-10-01 hasta=2026-10-31 filas=37 bytes=9KB ms=88 cliente=app-movil
2026-10-31T18:04:47-05:00 INFO   extractos    GET /cuentas/XXXX0562/movimientos desde=2026-10-01 hasta=2026-10-31 filas=287431 bytes=61MB ms=14210 cliente=portal-empresas
2026-10-31T18:04:47-05:00 DEBUG  bd           consulta=movimientos_por_rango plan="INDEX RANGE SCAN idx_mov_fecha" filas_examinadas=4812330 filas_devueltas=287431 ms=9870
2026-10-31T18:05:30-05:00 INFO   extractos    GET /cuentas/XXXX0930/movimientos desde=2026-10-01 hasta=2026-10-31 filas=241907 bytes=52MB ms=12960 cliente=portal-empresas
2026-10-31T18:06:00-05:00 INFO   portal-emp   job=conciliacion-cierre-mes inicio empresas=412 paralelismo=40
2026-10-31T18:08:00-05:00 METRIC extractos    rps=131 p95_ms=3900 p99_ms=15800 errores_5xx=1.2%
2026-10-31T18:08:00-05:00 METRIC jvm          heap_uso=91% pausa_gc_max_ms=2100
2026-10-31T18:09:14-05:00 WARN   extractos    pool de conexiones agotado activas=50 en_espera=187 espera_max_ms=8000
2026-10-31T18:09:15-05:00 ERROR  extractos    GET /cuentas/XXXX0123/movimientos ms=8003 estado=503 causa="timeout obteniendo conexion"
2026-10-31T18:10:00-05:00 METRIC bd           cpu=71% conexiones_activas=50/50 lecturas_logicas_s=38.4M
2026-10-31T18:11:02-05:00 ERROR  extractos    GET /cuentas/XXXX0387/movimientos ms=8001 estado=503 causa="timeout obteniendo conexion"
2026-10-31T18:12:40-05:00 WARN   jvm          pausa_gc_ms=3400 causa="asignacion de objeto grande" tamano=74MB
2026-10-31T18:15:00-05:00 INFO   soporte      ticket INC-88412 abierto: "la app no carga movimientos"
2026-10-31T18:18:00-05:00 INFO   soporte      hipotesis: regresion de v3.8.2 (desplegada 17:55)
2026-10-31T18:20:00-05:00 METRIC extractos    rps=140 p95_ms=7900 p99_ms=8000 errores_5xx=18.6%
2026-10-31T18:24:30-05:00 INFO   operaciones  pool de conexiones ampliado de 50 a 100
2026-10-31T18:30:00-05:00 METRIC bd           cpu=96% conexiones_activas=100/100 lecturas_logicas_s=81.2M espera_io_ms=420
2026-10-31T18:30:00-05:00 METRIC extractos    rps=139 p95_ms=8000 p99_ms=8000 errores_5xx=24.1%
2026-10-31T18:31:10-05:00 WARN   transferencias lectura de saldo p95_ms=2300 (habitual 40); comparte la base de datos con extractos
2026-10-31T18:38:00-05:00 INFO   operaciones  rollback a extractos v3.8.1 iniciado
2026-10-31T18:41:00-05:00 INFO   deploy       extractos v3.8.1 desplegado
2026-10-31T18:45:00-05:00 METRIC extractos    rps=137 p95_ms=8000 p99_ms=8000 errores_5xx=22.9%
2026-10-31T18:46:20-05:00 INFO   extractos    GET /cuentas/XXXX1177/movimientos desde=2026-10-01 hasta=2026-10-31 filas=339120 bytes=74MB ms=21400 cliente=portal-empresas
2026-10-31T18:47:05-05:00 INFO   extractos    GET /cuentas/XXXX0241/movimientos desde=2026-10-25 hasta=2026-10-31 filas=9 bytes=2KB ms=7420 cliente=app-movil
2026-10-31T18:50:00-05:00 INFO   soporte      hipotesis de regresion descartada: el rollback no cambio la latencia
2026-10-31T18:52:00-05:00 METRIC portal-emp   job=conciliacion-cierre-mes empresas_procesadas=188/412 solicitudes_en_curso=40
2026-10-31T18:55:00-05:00 INFO   operaciones  propuesta: cache de respuestas para extractos (no aplicada)
2026-10-31T18:58:30-05:00 INFO   operaciones  job conciliacion-cierre-mes pausado por portal-empresas
2026-10-31T19:00:00-05:00 METRIC extractos    rps=96 p95_ms=2100 p99_ms=7600 errores_5xx=3.4%
2026-10-31T19:03:00-05:00 METRIC bd           cpu=44% conexiones_activas=27/100 lecturas_logicas_s=4.1M
2026-10-31T19:05:00-05:00 METRIC extractos    rps=92 p95_ms=640 p99_ms=1500 errores_5xx=0.0%
2026-10-31T19:06:00-05:00 METRIC jvm          heap_uso=46% pausa_gc_max_ms=180
2026-10-31T19:07:00-05:00 INFO   extractos    GET /cuentas/XXXX0241/movimientos desde=2026-10-25 hasta=2026-10-31 filas=9 bytes=2KB ms=61 cliente=app-movil
2026-10-31T19:08:00-05:00 INFO   soporte      ticket INC-88412 mitigado; job reprogramado para el 1 de noviembre a las 02:00
2026-10-31T19:09:00-05:00 INFO   portal-emp   el job consulta el extracto mensual completo de cada empresa en una sola llamada
2026-10-31T19:10:00-05:00 INFO   soporte      causa raiz pendiente
```

### 4.2 Contrato de API o sistema bajo prueba

Servicio de transferencias (lo construyes tú). Todas las solicitudes llevan Authorization: Bearer <jwt>.

- POST /v1/transferencias. Encabezado Idempotency-Key (UUID generado por el canal). Cuerpo: cuentaOrigen, entidadDestino ("1001" para la cooperativa o el código de 4 dígitos de otra entidad), cuentaDestino, tipoDocumentoDestino (CC, CE o NIT), documentoDestino y valor (entero en pesos). Respuesta: id, estado (APLICADA, EN_PROCESO, RECHAZADA o REVERSADA), valor, gmf, debitoTotal y, si aplica, codigo de rechazo (SALDO_INSUFICIENTE, CUENTA_NO_OPERABLE, VALOR_INVALIDO o DESTINO_INVALIDO). Los códigos HTTP los defines tú.
- GET /v1/transferencias/{id}. Devuelve la misma estructura con el estado actual.
- GET /v1/cuentas/{numeroCuenta}/movimientos?desde=AAAA-MM-DD&hasta=AAAA-MM-DD. Devuelve los movimientos de la cuenta en el rango: id, fechaHora, tipo, concepto, valor y referencia.

Solicitudes de ejemplo para tus pruebas:

| # | cliente | cuentaOrigen | entidadDestino | cuentaDestino | documentoDestino | valor |
|---|---|---|---|---|---|---|
| S1 | C-501 | 1001-0001-23 | 1001 | 1001-0002-41 | CC 71654320 | 1000000 |
| S2 | C-502 | 1001-0003-87 | 1007 | 4455-1290-33 | CC 1017234567 | 500000 |
| S3 | C-501 | 1001-0002-41 | 1001 | 1001-0003-87 | CC 43871266 | 15800000 |

RIPI, red interbancaria (sistema externo; no hay ambiente disponible para la prueba).

- POST /ordenes. Cuerpo: referencia (de 1 a 20 caracteres alfanuméricos, única por entidad de origen durante 90 días), entidadOrigen, cuentaOrigen, entidadDestino, cuentaDestino, tipoDocumento, documento y valor. Respuesta 201: referencia, estado (ACEPTADA o RECHAZADA) y motivo. Si la referencia ya existe, responde 409 con el resultado original en el cuerpo. Responde 503 en su ventana de mantenimiento (domingos de 02:00 a 02:30).
- GET /ordenes/{referencia}. Devuelve el estado de la orden. Una orden aparece en esta consulta hasta 15 segundos después de recibida; antes responde 404.
- Latencia observada: p50 0,9 s y p99 6,5 s. El 0,3 % de las órdenes no recibe respuesta antes de 30 s, aunque RIPI sí las procese.
- Una orden ACEPTADA no se puede anular. Dos órdenes con referencias distintas son dos pagos.

### 4.3 Glosario del dominio

- Cooperativa: Cooperativa Financiera Altavista, código de entidad 1001.
- Cliente: titular de una o varias cuentas; su identificador viaja en el claim sub del token.
- Estados de cuenta: ACTIVA (opera sin restricción), INACTIVA (sin movimientos del titular en 12 meses; no admite débitos) y CERRADA.
- Cuenta de recaudo: cuenta empresarial que recibe pagos masivos de terceros (servicios públicos, colegios, convenios).
- GMF: gravamen a los movimientos financieros. Es el 4 por mil del valor de cada débito gravado, redondeado al peso más cercano, y se debita de la misma cuenta como un movimiento aparte con concepto GMF y la misma referencia de la transferencia.
- Cuenta exenta de GMF: una cuenta de ahorros que el titular marca como exenta. Sus débitos no pagan GMF mientras el acumulado de débitos gravables del mes calendario, incluido el débito actual, no supere 350 UVT; sobre la porción que supere ese tope sí se cobra.
- UVT 2026: 52.374 pesos.
- Traslado entre cuentas del mismo titular en la cooperativa: no genera GMF y no suma al acumulado de débitos gravables.
- Débito total: valor de la transferencia más el GMF que le corresponda.
- Reverso: movimiento que compensa uno anterior. Los movimientos nunca se modifican ni se borran.
- Extracto: lista de movimientos de una cuenta en un rango de fechas.
- RIPI: red interbancaria de pagos inmediatos que liquida las transferencias entre entidades.


## 5. Lo que debes resolver

### 5.1 Parte 1: Servicio y modelo de datos (30 min)

Construir desde cero el servicio con los 3 endpoints y las 3 entidades descritos, con sus reglas de negocio y pruebas unitarias.

Contrato en la sección 4.2. Una transferencia sale solo de una cuenta ACTIVA del cliente autenticado, por un valor entero de 1 a 20.000.000, y se rechaza con SALDO_INSUFICIENTE si el saldo no cubre el débito total. Sus movimientos (débito, GMF si corresponde y crédito si el destino es de la cooperativa) se registran en la misma operación que actualiza los saldos. Las transferencias internas se aplican en línea; las dirigidas a otras entidades quedan EN_PROCESO hasta la Parte 2. Las cuentas CERRADAS no reciben abonos. El extracto devuelve los movimientos de una cuenta del cliente en el rango pedido. Carga las 20 filas de la sección 4.1; prueba S1, S2 y S3.

Entregables de esta parte: código del servicio, pruebas unitarias, README.md.

### 5.2 Parte 2: Integración resiliente y seguridad (25 min)

Integrar el servicio con el sistema externo descrito (que puede fallar o responder lento), garantizar idempotencia, proteger los datos sensibles y agregar una prueba de contrato.

Envía a RIPI las transferencias a otras entidades según la sección 4.2. El débito total se aplica al aceptar la solicitud; si RIPI rechaza la orden, se reversa con movimientos de reverso y la transferencia queda REVERSADA. Una solicitud repetida por el canal produce una sola transferencia y una sola orden. Protege documentos y cuentas según la sección 6. Simula RIPI y escribe una prueba de contrato de lo que tu servicio espera de él.

Entregables de esta parte: código de la integración, prueba de contrato.

### 5.3 Parte 3: Diagnóstico, riesgos y extensión (20 min)

Analizar el incidente descrito con sus logs y métricas, llegar a la causa raíz y reflejar la prevención en tu solución; registrar los riesgos técnicos, medir el endpoint más exigido y dejar una guía para que un desarrollador junior extienda el servicio.

Con el registro de la sección 4.1, INCIDENTE.md presenta la línea de tiempo, las hipótesis descartadas con su evidencia, la causa raíz y la prevención, que debe verse en tu extracto. RIESGOS.md, los riesgos técnicos de tu solución con probabilidad, impacto y mitigación. Mide el endpoint que consideres más exigido en las condiciones de la sección 6; comando y resultado van en el README. GUIA-EXTENSION.md debe permitir a un desarrollador nuevo agregar, sin ayuda, un endpoint que consulte el saldo de una cuenta.

Entregables de esta parte: INCIDENTE.md, RIESGOS.md, GUIA-EXTENSION.md.


## 6. Requisitos no funcionales y restricciones

- Stack: el que elijas entre las tecnologías de IAS (Java, C#, Python o TypeScript; base relacional o documental), levantable en local con un comando.
- Volumen: 1,2 millones de cuentas y 181 millones de movimientos. 38 cuentas de recaudo superan 200.000 movimientos al mes, concentrados en los dos últimos días; el portal de empresas consulta su extracto mensual completo para conciliar.
- Rendimiento: p95 de POST /v1/transferencias hasta 1,5 s; p95 del extracto hasta 800 ms para cualquier cuenta.
- Canales: la app y la web esperan 8 s la respuesta de POST /v1/transferencias y, si no llega, reintentan una vez con la misma Idempotency-Key. Un cliente puede operar una cuenta desde ambos a la vez.
- Seguridad: JWT HS256 con el id del cliente en sub y secreto por variable de entorno; cada cliente solo ve y opera sus cuentas. Cuentas y documentos completos no van en logs ni errores (solo últimos 4 dígitos); el documento del beneficiario se guarda cifrado.
- Dinero en pesos enteros; horas de Colombia (UTC-5).

## 7. Verificación y calidad

Tu entrega debe incluir pruebas automatizadas que se ejecuten con un solo comando documentado en el README, y al menos una verificación no funcional: una prueba de carga ligera o un presupuesto de rendimiento medido sobre el endpoint más exigido. Indica en DECISIONES.md qué probaste, qué no y por qué.

## 8. Registro de decisiones

DECISIONES.md es obligatorio y se evalúa tanto como la solución. Registra cada decisión que tomes, no solo las grandes: tecnología, arquitectura, patrones, diseño, datos, seguridad, rendimiento, pruebas y lo que decidiste no hacer. Para cada una explica qué alternativas consideraste y por qué elegiste la tuya en este contexto. En la sustentación tendrás que defender cada decisión registrada.

```markdown
# Registro de decisiones — DS-BE-20261119-g0ev
Inicio: <hora> · Fin de la Parte 1: <hora> · Fin: <hora>

## Supuestos
| # | Supuesto | Por qué lo asumí | Qué cambiaría si es falso |
|---|---|---|---|

## Decisiones
### D-01 <Título corto>
- **Tema:** stack | arquitectura | patrón | diseño | datos | seguridad | rendimiento | pruebas | operación | proceso | otro
- **Contexto:** qué problema o restricción obliga a decidir.
- **Alternativas consideradas:** al menos dos, con pros y contras en este contexto.
- **Decisión:** qué elegí.
- **Por qué:** la razón determinante, con datos del enunciado si aplica.
- **Consecuencias y trade-offs:** qué gano, qué sacrifico, qué deuda acepto.
- **Dónde se ve:** archivo, componente, commit o artefacto.

(Una entrada por cada decisión: no solo las grandes. Incluye lo que decidiste no hacer.)

## Lo que dejé fuera y por qué

## Si tuviera más tiempo
```

## 9. Uso de IA

Puedes usar asistentes de IA durante la prueba. No necesitas entregar tus conversaciones con la IA.
Ten presente que la evaluación no termina con la entrega. En una sustentación de 30 minutos, sin asistencia de IA, tendrás que:
- explicar tu solución de memoria y recorrerla sin ayuda;
- defender cada decisión de DECISIONES.md y las alternativas que descartaste;
- adaptar tu solución en vivo a un cambio que se te planteará;
- responder por cualquier parte de lo que entregaste.

Lo que no puedas explicar o defender en la sustentación no cuenta como evidencia, aunque esté en la entrega. Usa la IA como apoyo, pero toma tú cada decisión y asegúrate de entender todo lo que entregas.

## 10. Criterio de completitud

Tu prueba está completa cuando se cumple todo lo siguiente:
- Parte 1: Los 3 endpoints responden según las reglas de negocio y sus pruebas unitarias pasan con un solo comando.
- Parte 2: La integración maneja fallas y reintentos sin duplicar operaciones, los datos sensibles están protegidos y la prueba de contrato pasa.
- Parte 3: INCIDENTE.md tiene causa raíz con evidencia, RIESGOS.md tiene probabilidad, impacto y mitigación, y GUIA-EXTENSION.md permite agregar un endpoint sin ayuda.
- DECISIONES.md registra cada decisión con sus alternativas y las tres horas.

Una parte incompleta se evalúa por lo que muestra; lo que no alcanzaste a hacer se explorará en la sustentación.

## 11. Entrega

Entrega un repositorio Git con commits pequeños y descriptivos (la historia de commits se revisa) y un README con los comandos para instalar, ejecutar y probar.

Archivos obligatorios:
- `README.md`
- `DECISIONES.md`
- `INCIDENTE.md`
- `RIESGOS.md`
- `GUIA-EXTENSION.md`
