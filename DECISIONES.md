# Decisiones — DS-BE-20261119-g0ev
Inicio: 11:05 · Fin Parte 1: 12:40 · Fin: 13:05 (Parte 3 sin hacer)

## Supuestos
- Transferencia a otra entidad (≠ 1001): débito inmediato y estado `EN_PROCESO` hasta que RIPI responda.
- Traslado entre cuentas del mismo titular: sin GMF ni acumulado gravable.
- Exención GMF: solo AHORROS marcadas, hasta 350 UVT/mes (UVT 52.374).
- Destino inválido, cuenta no operable o valor fuera de 1–20.000.000: `RECHAZADA` con 422 y se guarda, para que el reintento con la misma `Idempotency-Key` reciba lo mismo.
- El cliente es el `sub` del JWT; es dueño de las cuentas con su `cliente`.
- Extracto: días de Colombia inclusivos, máximo 31 días.

## Decisiones
| # | Decisión | Por qué |
|---|---|---|
| D-01 | Java 21 + Spring Boot 3.5, Gradle | Stack vigente; un comando para correr y probar |
| D-02 | WebFlux + R2DBC | Evita bloquear hilos esperando la BD (causa del incidente) |
| D-03 | H2 en memoria | Practicidad; PostgreSQL es lo ideal por rendimiento |
| D-04 | Arquitectura hexagonal | El dominio no depende del framework |
| D-05 | JWT HS256, secreto por variable de entorno | Lo pide la sección 6 |
| D-06 | Documento cifrado (AES-GCM) y cuentas enmascaradas | No exponer datos sensibles |
| D-07 | Idempotencia en la tabla `transferencia` | Un reintento no duplica |
| D-08 | Bloqueo de la cuenta origen y reintento ante deadlock | Evita doble gasto |
| D-09 | Dinero como `long`, GMF exacto, tiempo en UTC | Sin errores de redondeo ni de zona |
| D-10 | Extracto con paginación por cursor e índice | Rápido con muchos movimientos |
| D-11 | Errores como Problem Details sin datos sensibles | Respuestas seguras y uniformes |
| D-12 | Constantes reunidas en `Constantes.java` | Un solo lugar, agrupadas |
| D-13 | RIPI asíncrono con outbox | El POST no espera a RIPI y no se pierde la orden |
| D-14 | Reenviar con la misma referencia; un timeout nunca revierte | RIPI responde 409 con el resultado original |
| D-15 | Timeout 10 s, 5 reintentos con backoff y circuit breaker | RIPI es inestable; 503 no gasta reintentos |
| D-16 | Reverso devuelve valor y GMF (`REVERSO`) | Si RIPI rechaza, el cliente recupera todo |
| D-17 | Mock de RIPI solo en pruebas | Decisión del responsable |

## No hecho
- Parte 3: `INCIDENTE.md`, `RIESGOS.md`, `GUIA-EXTENSION.md` y medición de carga.
- Sin reproceso ni alerta para órdenes con reintentos agotados.
- Sin mock de RIPI en `bootRun`: esas órdenes quedan `EN_PROCESO`.

## Con más tiempo
- PostgreSQL con Testcontainers y prueba de carga.
- Caché de extractos de rangos cerrados.
- Clave JWT asimétrica y cifrado con KMS.
