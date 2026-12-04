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

ZooKeeper (:2181) coordina el clúster Kafka (3 brokers :9092–9094)
Kafka UI (:8090) · kafka-admin-ms (:8084)
```

Stack local: `docker/kafka` → **ZooKeeper + 3 brokers Kafka + Kafka UI**. Bootstrap: `localhost:9092,9093,9094`. Réplicas **3** y `min.insync.replicas=2` (así `acks=all` del productor exige quorum de escritura). Las apps no hablan con ZooKeeper.

---

## 3. ZooKeeper en este proyecto

ZooKeeper (`ep5-zookeeper`, puerto **2181**) coordina el **clúster de 3 brokers** en modo ZK (Confluent 7.5):

- Metadatos de brokers, controller y tópicos/particiones
- Cada broker usa `KAFKA_ZOOKEEPER_CONNECT: zookeeper:2181`
- **No** transporta cotizaciones ni reemplaza Rabbit; el stream va por Kafka

Archivo: `docker/kafka/docker-compose.yml` (`kafka1`/`kafka2`/`kafka3`).

---

## 4. Tópicos, productor y consumidores

| Tópico | Uso |
| --- | --- |
| `mercado.usd-clp` / `mercado.eur-clp` | Log de cotizaciones por fecha (historial / liquidar) |
| `mercado.*.DLT` | Dead letter tras error / reintentos |
| `fx.ultima-cotizacion` | Compactado: solo la última tasa por key USD/EUR |

### Parámetros por tópico

Configurados en `fx.mercado` / `fx.dlt` / beans `NewTopic` (`KafkaTopologiaConfig`). RF = `fx.replication-factor` (**3**). Todos llevan `min.insync.replicas=2`.

| Tópico | Particiones | RF | retention.ms | cleanup.policy | Justificación |
| --- | --- | --- | --- | --- | --- |
| `mercado.usd-clp` | 3 | 3 | 5184000000 (60 d) | delete | Plazo de rendición de viáticos por `fechaCompra`; varias particiones para el stream |
| `mercado.eur-clp` | 3 | 3 | 5184000000 (60 d) | delete | Igual que USD |
| `mercado.usd-clp.DLT` | 1 | 3 | 5184000000 (60 d) | delete | Auditoría / revisión manual de poison messages; 1 partición basta |
| `mercado.eur-clp.DLT` | 1 | 3 | 5184000000 (60 d) | delete | Igual que DLT USD |
| `fx.ultima-cotizacion` | 1 | 3 | n/a (compact) | compact | Estado actual por moneda; `segment.ms=60s` y `min.cleanable.dirty.ratio=0.1` para ver compactación en demo |

Kafka borra por **segmento**: `retention.ms` es un mínimo garantizado de conservación, no un corte exacto al milisegundo.

| Group id | Función |
| --- | --- |
| `fx-monitor` | Alerta si la tasa varía ≥ umbral (`fx.umbral-alerta-porcentaje`) |
| `fx-historial` | Reconstruye `CotizacionStore` (clave `moneda\|fecha`) para liquidar |

- **Productor:** publica al tópico de mercado **y** a `fx.ultima-cotizacion` (misma key = moneda).
- **Store en memoria + retención Kafka:** `fx-historial` hace `seekToBeginning` al arrancar para repoblar el store desde el log.
- **Idempotencia:** `put` por fecha; liquidación backend idempotente si ya hay `montoClp`.

Código: `CotizacionProductor`, `CotizacionHistorialConsumidor`, `CotizacionConsumidores`, `CotizacionStore`, `KafkaTopologiaConfig`, `FxProperties`.

---

## 5. FixedBackOff y DLT

```java
new DeadLetterPublishingRecoverer(template,
    (record, ex) -> new TopicPartition(record.topic() + ".DLT", -1)); // -1: elige Kafka (DLT de 1 partición)
new DefaultErrorHandler(recoverer, new FixedBackOff(1_000L, 2L));
handler.addNotRetryableExceptions(IllegalArgumentException.class);
```

| Decisión | Motivo |
| --- | --- |
| **FixedBackOff(1s, 2 reintentos)** | Dato inválido o fallo corto; intervalo fijo y demostrable |
| **Sufijo `.DLT` + partición -1** | Coincide con `NewTopic`; DLT tiene 1 partición (no reusar `record.partition()`) |
| **`IllegalArgumentException` no reintentable** | `tasaClp ≤ 0` → DLT sin esperar en vano |

Evidencia: `tasaClp = -1` → `mercado.*.DLT`. También `ErrorHandlingDeserializer` en `application.yml`.

---

## 6. Puente de negocio (panel)

1. Solicitud con `moneda` (CLP/USD/EUR) y `fechaCompra`.
2. Al **aprobar** (o `POST /presupuestos/{id}/liquidar`) el backend llama `fx-ms`.
3. Persiste `montoClp`; el front muestra gasto, cotización del día y **monto a devolver**.
4. Rabbit sigue publicando `solicitud.decidida`.

Archivos: `backend/.../fx/CotizacionCliente.java`, `SolicitudPresupuestoService.java`, `frontend/.../presupuestos-panel.tsx`, migración `V4__moneda_fecha_compra.sql`.

---

## 7. kafka-admin-ms (`:8084`)

### Tópicos

| Método | Ruta | Descripción |
| --- | --- | --- |
| GET | `/api/topicos` | Lista (+ configs) |
| GET | `/api/topicos/{nombre}` | Detalle; **404** si no existe |
| POST | `/api/topicos` | Crea tópico |
| POST | `/api/topicos/{nombre}/particiones` | `createPartitions` (`totalCount` > actual) |
| PUT | `/api/topicos/{nombre}/config` | Config (p. ej. `retention.ms`) |
| DELETE | `/api/topicos/{nombre}` | Elimina; **404** si no existe |

### Consumer groups

| Método | Ruta | Descripción |
| --- | --- | --- |
| GET | `/api/grupos` | `listConsumerGroups` |
| GET | `/api/grupos/{id}` | Miembros, offsets y **lag** |
| DELETE | `/api/grupos/{id}` | Elimina el group |
| POST | `/api/grupos/{id}/offsets/reset` | `alterConsumerGroupOffsets` (grupo sin consumidores activos) |

Ejemplo reset:

```bash
curl -X POST http://localhost:8084/api/grupos/fx-historial/offsets/reset \
  -H 'Content-Type: application/json' \
  -d '{"offsets":[{"topic":"mercado.usd-clp","partition":0,"offset":0}]}'
```

---

## 8. Cómo correr EP3 (local)

```bash
# Opción recomendada
./scripts/dev-up.sh          # Docker Kafka (+ Rabbit si aplica) + jars
./scripts/dev-down.sh        # parar

# Manual
docker compose -f docker/kafka/docker-compose.yml up -d
# UI: http://localhost:8090 · bootstrap: localhost:9092,9093,9094 · ZK: 2181
# Si cambias de 1→3 brokers: down -v y up de nuevo (tópicos viejos con RF=1 no sirven)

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
