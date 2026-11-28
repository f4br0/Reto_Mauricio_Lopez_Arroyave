# Servicio de transferencias — Cooperativa Financiera Altavista (Parte 1)

Spring Boot 3.5 · Java 21 · WebFlux + R2DBC (H2 en memoria) · Arquitectura hexagonal.

## Ejecutar

Requiere JDK 21 (si tu `java` por defecto es otro, define `JAVA_HOME`). Gradle viene en el wrapper.

```powershell
$env:JAVA_HOME = "C:\Program Files\Amazon Corretto\jdk21.0.11_10"   # solo si hace falta
.\gradlew.bat bootRun        # levanta en http://localhost:8080 con las 6 cuentas y 14 movimientos de la sección 4.1
.\gradlew.bat test           # pruebas unitarias + integración (57 pruebas)
```

Parte 2 (RIPI): las transferencias a otra entidad se envían en segundo plano a `RIPI_BASE_URL` (por defecto `http://localhost:9090`). No hay mock ejecutable: en `bootRun` esas órdenes reintentan y quedan EN_PROCESO; el mock (MockWebServer) vive solo en las pruebas.

Variables de entorno (en `bootRun` y `test` tienen un valor solo de desarrollo si no las defines):

| Variable | Uso |
|---|---|
| `JWT_SECRET` | Secreto HS256 para validar el JWT (mínimo 32 bytes). |
| `DOCUMENT_ENCRYPTION_KEY` | Clave AES-256 en Base64 (32 bytes) con la que se cifra el documento del beneficiario. |

Token de desarrollo (el `sub` del JWT es el id del cliente dueño de las cuentas):

```powershell
$t = .\scripts\token.ps1 -Cliente C-501      # C-501 dueño de 1001-0001-23 y 1001-0002-41
```

## Endpoints

Todos exigen `Authorization: Bearer <jwt>`. Los errores son Problem Details (RFC 7807) y solo muestran los últimos 4 dígitos de las cuentas.

| Método | Ruta | Respuesta |
|---|---|---|
| POST | `/v1/transferencias` (header `Idempotency-Key`: UUID) | 201 `APLICADA` · 202 `EN_PROCESO` (entidad externa) · 422 `RECHAZADA` con `codigoRechazo` · 400 · 403 · 404 · 409 |
| GET | `/v1/transferencias/{id}` | 200 · 403 · 404 |
| GET | `/v1/cuentas/{numero}/movimientos?desde&hasta[&limite&cursor]` | 200 con arreglo de movimientos; si hay más, el cursor viene en el header `X-Siguiente-Cursor` |

Un reintento con la misma `Idempotency-Key` y el mismo cuerpo devuelve el resultado original (header `Idempotent-Replayed: true`); con otro cuerpo, 409.
El extracto: `desde`/`hasta` son fechas de Colombia inclusivas (máx. 31 días), `limite` máx. 500, orden estable por (`fechaHora`, `id`), fechas con milisegundos y offset `-05:00`.

## Escenarios de la sección 4.2

```powershell
$h = @{ Authorization = "Bearer $t"; 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$s1 = '{"cuentaOrigen":"1001-0001-23","entidadDestino":"1001","cuentaDestino":"1001-0002-41","tipoDocumentoDestino":"CC","documentoDestino":"71654320","valor":1000000}'
Invoke-RestMethod http://localhost:8080/v1/transferencias -Method Post -Headers $h -Body $s1 -ContentType application/json
```

| Escenario | Resultado esperado (cubierto por pruebas) |
|---|---|
| S1 1.000.000 de 1001-0001-23 a 1001-0002-41 (mismo titular) | 201 APLICADA, GMF 0, saldos 1.450.000 y 16.800.000 |
| S2 500.000 de 1001-0003-87 a entidad 1007 (token `C-502`) | 202 EN_PROCESO, GMF 1.076, débito 501.076, saldo 18.398.924 |
| S3 15.800.000 de 1001-0002-41 a 1001-0003-87 | 422 RECHAZADA `SALDO_INSUFICIENTE`, GMF 63.200, débito requerido 15.863.200, sin movimientos |

## Pruebas

- `TransferenciaServiceTest`, `ExtractoServiceTest`, `GmfCalculatorTest`, `CifradorAesGcmTest`: lógica de negocio con puertos en memoria.
- `TransferenciasApiIntegrationTest`: API real con WebTestClient, JWT HS256 reales y R2DBC/H2: S1–S3, 401/403/400/409, paginación, cifrado, 10 transferencias concurrentes (nunca saldo negativo), reintento simultáneo con la misma `Idempotency-Key`, y transferencias cruzadas A↔B sin pérdida de dinero.

La base es H2 en memoria: los datos se reinician en cada arranque. PostgreSQL es lo ideal para producción; ver `DECISIONES.md`.
