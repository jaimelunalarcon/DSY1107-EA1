# DSY1107 — EP3 Kafka (cotizaciones FX + liquidación de viáticos)

Repositorio: https://github.com/jaimelunalarcon/DSY1107-EA1

## 1. Entrega actual (EP3)

Esta entrega adapta el negocio de **presupuestos / viáticos** a un **stream de cotizaciones USD/EUR→CLP** con **Apache Kafka**, sin reemplazar RabbitMQ.

| Necesidad de negocio | Cómo la resuelve Kafka |
| --- | --- |
| Cotización del día de compra (`fechaCompra`) | Log retenido en tópicos `mercado.usd-clp` / `mercado.eur-clp` |
| Varios lectores del mismo dato | Consumer groups `fx-monitor` y `fx-historial` |
| Liquidar al aprobar | Backend consulta `fx-ms` → `montoClp = monto × tasa` |
| Mensajes inválidos | Validación + `FixedBackOff` + DLT `*.DLT` |

**No sustituye EP2:** Rabbit sigue siendo la cola operativa (`solicitud.creada` / `solicitud.decidida`). Kafka alimenta el dato de mercado; al aprobar, Rabbit publica la decisión como siempre.

### 1.1 Contexto breve (EA1 + EP2)

| Entrega | Rol (resumen) |
| --- | --- |
| **EA1** | SPA React + Cognito PKCE + API Gateway + backend presupuestos (ECS/RDS) |
| **EP2** | RabbitMQ (notificación, ticket, DLQ) + `rabbit-admin-ms` |
| **EP3** | Kafka + ZooKeeper + `fx-ms` + `kafka-admin-ms` + puente `moneda` / `fechaCompra` / `montoClp` |

Detalle Rabbit/Cognito: secciones al final y `arquitectura.mmd`.

---

## 2. Arquitectura EP3

```text
Frankfurter (o mock)
        |
        v
   fx-ms productor  ----->  mercado.usd-clp / mercado.eur-clp
        |                              |
        |                    +---------+----------+
        |                    |                    |
        |              fx-monitor           fx-historial
        |           (alertas Δ%)         (CotizacionStore)
        |                                         |
        |                                         v
   GET /api/cotizaciones/{moneda}?fecha=... <--- store / Frankfurter
        ^
        |
   Backend (aprobar / liquidar) ---> montoClp en BD
        |
        +-- Rabbit (EP2) solicitud.decidida --> tickets

ZooKeeper (:2181) coordina el broker Kafka (:9092)
Kafka UI (:8090) · kafka-admin-ms (:8084)
```

Stack local: `docker/kafka` → **ZooKeeper + Kafka + Kafka UI**. Las apps (`fx-ms`, `kafka-admin-ms`, backend) hablan con el **broker** (`localhost:9092`), no con ZooKeeper.

---

## 3. ZooKeeper en este proyecto

ZooKeeper (`ep5-zookeeper`, puerto **2181**) es el servicio de **coordinación** del Kafka en modo ZK (imagen Confluent 7.5):

- Metadatos de brokers, controller y tópicos/particiones
- Kafka arranca con `depends_on: zookeeper` y `KAFKA_ZOOKEEPER_CONNECT: zookeeper:2181`
- **No** transporta cotizaciones ni reemplaza Rabbit; el stream va por Kafka

Archivo: `docker/kafka/docker-compose.yml`.

---

## 4. Tópicos, productor y consumidores

| Tópico | Uso |
| --- | --- |
| `mercado.usd-clp` | Eventos `CotizacionMensaje` USD→CLP |
| `mercado.eur-clp` | Eventos `CotizacionMensaje` EUR→CLP |
| `mercado.*.DLT` | Dead letter tras error / reintentos |

| Group id | Función |
| --- | --- |
| `fx-monitor` | Alerta si la tasa varía ≥ umbral (`fx.umbral-alerta-porcentaje`) |
| `fx-historial` | Reconstruye `CotizacionStore` (clave `moneda\|fecha`) para liquidar |

- **Productor:** `CotizacionProductor` publica ~cada 60s (Frankfurter; mock si la API falla). Key = moneda.
- **Store en memoria + retención Kafka:** `CotizacionStore` no sobrevive un reinicio del proceso. Por eso `fx-historial` implementa `ConsumerSeekAware` y hace **`seekToBeginning`** en la primera asignación de cada partición: vuelve a leer el log retenido y repuebla el store. Sin eso, los offsets ya committeados dejarían el store vacío y las consultas caerían a `frankfurter-directo`, contradiciendo el uso de Kafka como historial por fecha.
- **Idempotencia:** el store hace `put` por fecha; reprocesar el log no duplica efectos. La liquidación en backend es idempotente si ya existe `montoClp`.

Código clave:

- `fx-ms/.../servicio/CotizacionProductor.java`
- `fx-ms/.../kafka/CotizacionHistorialConsumidor.java` (`seekToBeginning`)
- `fx-ms/.../kafka/CotizacionConsumidores.java` (`fx-monitor`)
- `fx-ms/.../servicio/CotizacionStore.java`
- `fx-ms/.../config/KafkaTopologiaConfig.java`

---

## 5. FixedBackOff y DLT

En `KafkaTopologiaConfig`:

```java
new DeadLetterPublishingRecoverer(template,
    (record, ex) -> new TopicPartition(record.topic() + ".DLT", record.partition()));
new DefaultErrorHandler(recoverer, new FixedBackOff(1_000L, 2L));
handler.addNotRetryableExceptions(IllegalArgumentException.class);
```

| Decisión | Motivo |
| --- | --- |
| **FixedBackOff(1s, 2 reintentos)** | Errores típicos son dato inválido o fallo corto; intervalo fijo, predecible y fácil de evidenciar |
| **Sufijo `.DLT`** | El default de Spring es `-dlt`; aquí se fuerza `.DLT` para coincidir con los `NewTopic` |
| **`IllegalArgumentException` no reintentable** | `tasaClp ≤ 0` no mejora con espera → DLT |

Evidencia típica: publicar `tasaClp = -1` → mensaje en `mercado.eur-clp.DLT` (Kafka UI).

También: `ErrorHandlingDeserializer` en `application.yml` para no trabar el group con JSON corrupto.

---

## 6. Puente de negocio (panel)

1. Solicitud con `moneda` (CLP/USD/EUR) y `fechaCompra`.
2. Al **aprobar** (o `POST /presupuestos/{id}/liquidar`) el backend llama `fx-ms`.
3. Persiste `montoClp`; el front muestra gasto, cotización del día y **monto a devolver**.
4. Rabbit sigue publicando `solicitud.decidida`.

Archivos: `backend/.../fx/CotizacionCliente.java`, `SolicitudPresupuestoService.java`, `frontend/.../presupuestos-panel.tsx`, migración `V4__moneda_fecha_compra.sql`.

---

## 7. kafka-admin-ms (`:8084`)

| Método | Ruta | Descripción |
| --- | --- | --- |
| GET | `/api/topicos` | Lista (+ `retention.ms`) |
| POST | `/api/topicos` | Crea tópico |
| PUT | `/api/topicos/{nombre}/config` | Config (p. ej. `retention.ms`) |
| DELETE | `/api/topicos/{nombre}` | Elimina |

`retention.ms` controla cuánto tiempo el log conserva cotizaciones para liquidar por fecha.

---

## 8. Cómo correr EP3 (local)

```bash
# Opción recomendada
./scripts/dev-up.sh          # Docker Kafka (+ Rabbit si aplica) + jars
./scripts/dev-down.sh        # parar

# Manual
docker compose -f docker/kafka/docker-compose.yml up -d
# UI: http://localhost:8090 · bootstrap: localhost:9092 · ZK: 2181

cd fx-ms && ./mvnw -DskipTests package && java -jar target/fx-ms.jar          # :8083
cd kafka-admin-ms && ./mvnw -DskipTests package && java -jar target/kafka-admin-ms.jar  # :8084
cd backend && ./mvnw -DskipTests package && java -jar target/backend.jar     # :8080
./deploy.sh --config-local --api-local && cd frontend && npm run dev         # :5173
```

Publicar cotización de una fecha (demo liquidación):

```bash
curl -X POST 'http://localhost:8083/api/cotizaciones/publicar?moneda=USD&fecha=2026-11-10'
```

Requisitos: Java 21+, Docker, Node.

---

## 9. Por qué Kafka y no solo Rabbit

| | RabbitMQ (EP2) | Kafka (EP3) |
| --- | --- | --- |
| Rol | Cola de trabajo (notificar, ticket, ACK/DLQ) | Stream de mercado (muchos lectores, retención) |
| Modelo | Mensaje consumido y sale | Log; cada consumer group con su offset |
| Caso | `solicitud.creada` / `decidida` | `mercado.usd-clp` / `eur-clp` |

---

## 10. Estructura relevante

| Ruta | Contenido |
| --- | --- |
| `fx-ms/` | Productor, consumidores, store, API cotizaciones, DLT |
| `kafka-admin-ms/` | REST tópicos / config |
| `docker/kafka/` | ZooKeeper + Kafka + Kafka UI |
| `backend/` | Presupuestos + cliente fx + productor Rabbit |
| `frontend/` | Panel (moneda, fecha, monto a devolver) |
| `scripts/dev-up.sh` / `dev-down.sh` | Stack local demo |
| `arquitectura.mmd` | Diagrama completo (Cognito + Rabbit + Kafka) |
| `notificaciones-ms/` / `rabbit-admin-ms/` / `docker/rabbitmq/` | EP2 (contexto) |
| `terraform/` | EA1/EP2 en AWS (Cognito, API GW, ECS, RDS, Rabbit EC2) |

---

## 11. Antecedentes (EA1 / EP2) — referencia corta

- **Auth:** Cognito Hosted UI, PKCE; scopes `presupuestos/read|write|decidir`.
- **Rabbit:** exchange `presupuestos.exchange`, colas quorum, DLQ, ACK manual; admin en `:8082`.
- **AWS (lab):** Terraform + ECS backend/notificaciones/rabbit-admin; Kafka/fx en esta entrega se demuestran en local.

CI: workflows de compile/deploy frontend, backend y microservicios en `.github/workflows/`.
