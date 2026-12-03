# DSY1107 — Presupuestos (EA1 + EP2 RabbitMQ + EP5 Kafka)

## 1. Objetivo

El sistema gestiona **solicitudes de presupuesto** (trabajador crea/edita; administrador decide) con Cognito PKCE, API Gateway y backend Spring Boot en ECS. En EP2 se agrega mensajería asíncrona con **RabbitMQ**: al crear o decidir una solicitud el backend publica eventos; `notificaciones-ms` los consume (notificación, ticket y auditor DLQ). Un microservicio aparte (`rabbit-admin-ms`) administra topología por REST.

En **EP5** se suma **Kafka** para el stream de cotizaciones USD/EUR→CLP (`fx-ms`), sin reemplazar Rabbit: Rabbit sigue siendo la cola operativa; Kafka alimenta liquidaciones de viáticos por `fechaCompra`. `kafka-admin-ms` administra tópicos por REST. Cognito y el contrato base de `/presupuestos` se mantienen (se agregan `moneda`, `fechaCompra`, `montoClp` y `POST /{id}/liquidar`).

Repositorio: https://github.com/jaimelunalarcon/DSY1107-EA1

## 2. Arquitectura

```text
React (Amplify)
  |
  +--> Cognito OAuth2 Authorization Code + PKCE
          |
          v
      API Gateway (JWT + scopes)
          |
          v
      Backend Spring Boot (ECS)
          |
          +--> RDS PostgreSQL
          |
          +--> RabbitMQ (direct exchange)     [EP2 · ops]
          |         |
          |         +--> cola solicitud-creada --> Notificación
          |         +--> cola solicitud-decidida --> Ticket
          |         +--> DLX --> DLQ --> Auditor
          |
          +--> fx-ms HTTP (cotización por fecha)  [EP5 · liquidar]
                    ^
                    |
              Kafka topics mercado.usd-clp / mercado.eur-clp
                    ^
              fx-ms productor (Frankfurter) + grupos fx-monitor / fx-historial

Rabbit Admin (:8082) · Kafka Admin (:8084) · Kafka UI (:8090)
```

RabbitMQ corre en **EC2 + Docker** (3 nodos, colas quorum). Kafka local en `docker/kafka`. Backend, notificaciones y admins en **ECS Fargate** (Kafka/fx aún local o a desplegar). Diagrama: `arquitectura.mmd`.

## 3. Topología RabbitMQ

Nombres centralizados en `mensajeria` de cada `application.yml` (`MensajeriaProperties`). No van hardcodeados en el dominio.

| Recurso | Nombre |
| --- | --- |
| Exchange de negocio (direct) | `presupuestos.exchange` |
| Dead letter exchange (direct) | `presupuestos.dlx` |
| Cola notificaciones | `presupuestos.notificaciones.solicitud-creada` |
| Cola tickets | `presupuestos.tickets.solicitud-decidida` |
| DLQ | `presupuestos.dlq` |

| Exchange | Routing key | Cola destino |
| --- | --- | --- |
| `presupuestos.exchange` | `solicitud.creada` | `presupuestos.notificaciones.solicitud-creada` |
| `presupuestos.exchange` | `solicitud.decidida` | `presupuestos.tickets.solicitud-decidida` |
| `presupuestos.dlx` | `solicitud.dead` | `presupuestos.dlq` |

Declaración: `notificaciones-ms/.../mensajeria/RabbitTopologiaConfig.java` (beans `Queue` / `Exchange` / `Binding` por caso de uso). Colas **quorum** durables, con DLX, `x-delivery-limit` y TTL. El backend declara el exchange de publicación.

## 4. Flujo de eventos

- Al **crear** → publica `solicitud.creada` → listener de notificaciones.
- Al **decidir** (aprobar/rechazar) → publica `solicitud.decidida` → listener de tickets.

Productor: `backend/.../mensajeria/SolicitudEventoPublisher.java` (`@TransactionalEventListener(AFTER_COMMIT)`).  
Consumidores en `notificaciones-ms`: `SolicitudCreadaListener`, `SolicitudDecididaListener`, `DeadLetterListener`.

Si Rabbit falla al publicar, el negocio HTTP sigue; solo se registra el error.

## 5. Confiabilidad y entrega

- ACK **manual**, `prefetch: 1`.
- Error recuperable → NACK con requeue (hasta 3 intentos vía `x-delivery-count`).
- Error permanente / reintentos agotados / excepción inesperada → NACK sin requeue → DLQ.
- Política en `ManejoDeFallos`; el auditor loguea `x-death` en CloudWatch.

Demo forzada en el título de la solicitud:

| Marca | Efecto |
| --- | --- |
| `#temporal` | 3 reintentos y luego DLQ |
| `#permanente` | DLQ inmediata |

Listeners pausables: `GET/POST /api/listeners/...` en notificaciones-ms (útil para ver mensajes Ready en Management).

## 6. Clúster RabbitMQ

### 6.1 Local

`docker/rabbitmq/docker-compose.yml`: nodos `ep2-rabbitmq-1/2/3`, puertos AMQP `5672-5674`, Management `15672-15674`. Credenciales por defecto: `admin` / `admin123`.

### 6.2 AWS

Una EC2 con Docker Compose (3 contenedores). Management en `http://<IP_PUBLICA>:15672`. AMQP solo desde el SG de las tasks ECS.

Failover controlado (Session Manager):

```bash
sudo docker stop ep2-rabbitmq-2   # o el nodo que no exponga :15672
# cluster 2/3; colas quorum siguen; crear solicitud → ACK en CloudWatch
sudo docker start ep2-rabbitmq-2
```

Si se para `ep2-rabbitmq-1`, `:15672` cae; usar `:15673` / `:15674` o reiniciar el nodo 1.

**Nota:** los 3 nodos están en un solo host EC2: hay resiliencia a nivel de proceso/nodo Docker, no HA ante pérdida de toda la instancia.

## 7. Rabbit Admin REST API

Prefijo `/api/rabbitmq` (`rabbit-admin-ms`):

| Método | Ruta | Respuesta típica |
| --- | --- | --- |
| POST | `/api/rabbitmq/queues` | 201 + Location |
| GET | `/api/rabbitmq/queues/{nombre}` | 200 / 404 |
| DELETE | `/api/rabbitmq/queues/{nombre}` | 204 / 404 / 409 |
| DELETE | `/api/rabbitmq/queues/{nombre}/messages` | 200 |
| POST | `/api/rabbitmq/exchanges` | 201 |
| DELETE | `/api/rabbitmq/exchanges/{nombre}` | 204 / 404 |
| POST | `/api/rabbitmq/bindings` | 201 |
| DELETE | `/api/rabbitmq/bindings?exchange=&cola=&routingKey=` | 204 |

Controller delgado → `RabbitAdminService`. Recursos con prefijo `presupuestos.` protegidos (**409**). DTOs con `@Valid` → **400** si el nombre está vacío o la config es inválida.

## 8. EP5 — Kafka (cotizaciones USD/EUR)

### 8.1 Por qué Kafka y no Rabbit

| | RabbitMQ (EP2) | Kafka (EP5) |
| --- | --- | --- |
| Rol | Cola de trabajo (notificar, ticket, ACK/DLQ) | Stream de mercado (muchos lectores, retención) |
| Modelo | Mensaje consumido y sale de la cola | Log particionado; cada **consumer group** avanza su offset |
| Caso | `solicitud.creada` / `solicitud.decidida` | Cotizaciones `mercado.usd-clp` / `mercado.eur-clp` |

### 8.2 Tópicos y consumer groups

| Tópico | Contenido |
| --- | --- |
| `mercado.usd-clp` | Eventos `CotizacionMensaje` (USD→CLP) |
| `mercado.eur-clp` | Eventos `CotizacionMensaje` (EUR→CLP) |
| `*.DLT` | Dead letter tras reintentos |

| Group id | Función |
| --- | --- |
| `fx-monitor` | Alertas si la tasa varía ≥ umbral |
| `fx-historial` | Alimenta store en memoria para liquidar |

Productor: `fx-ms` consulta Frankfurter y publica cada ~60s. Validación + `DefaultErrorHandler` (backoff + DLT).

### 8.3 Puente de negocio (viáticos)

1. Solicitud con `moneda` USD/EUR y `fechaCompra`.
2. Al **aprobar** (o `POST /presupuestos/{id}/liquidar`), el backend llama `fx-ms` → `GET /api/cotizaciones/{moneda}?fecha=...`.
3. Calcula `montoClp = monto * tasa` y lo persiste; Rabbit sigue publicando `solicitud.decidida` como en EP2.

### 8.4 Local

```bash
docker compose -f docker/kafka/docker-compose.yml up -d
# Kafka UI: http://localhost:8090 · bootstrap: localhost:9092

cd fx-ms && ./mvnw spring-boot:run          # :8083
cd kafka-admin-ms && ./mvnw spring-boot:run # :8084
# Backend ya apunta fx.base-url=http://localhost:8083
```

### 8.5 Kafka Admin REST (`:8084`)

| Método | Ruta | Descripción |
| --- | --- | --- |
| GET | `/api/topicos` | Lista tópicos (+ retención) |
| POST | `/api/topicos` | Crea tópico (`nombre`, `particiones`, `replicas`, `retentionMs`) |
| DELETE | `/api/topicos/{nombre}` | Elimina |
| PUT | `/api/topicos/{nombre}/config` | Actualiza configs (p. ej. `retention.ms`) |

## 9. Seguridad (EA1)

- Cognito Hosted UI, Authorization Code + PKCE.
- Grupos `trabajadores` / `administradores`; Lambda pre-token agrega scopes.
- API Gateway valida JWT/scopes; backend resource server.

| Ruta | Scope |
| --- | --- |
| `GET /presupuestos` | `presupuestos/read` |
| `POST` / `PUT` / `DELETE` | `presupuestos/write` |
| `POST /presupuestos/{id}/decision` | `presupuestos/decidir` |

## 10. Frontend

SPA **React** (Vite) en Amplify. Config runtime en `frontend/public/config.json` (no subir secretos). Local: `./deploy.sh --config-local` y `npm run dev`. Formulario con moneda (CLP/USD/EUR) y fecha de compra; al aprobar se muestra `montoClp` si aplica.

## 11. Ejecución

### AWS (entrega)

```bash
cd terraform && terraform apply
terraform output rabbitmq_management_url

./scripts/publicar-ecs.sh
./scripts/publicar-ms-ecs.sh notificaciones-ms
./scripts/publicar-ms-ecs.sh rabbit-admin-ms
./deploy.sh
```

| Pieza | Dónde |
| --- | --- |
| RabbitMQ 3 nodos | EC2 + Docker |
| backend / notificaciones / admin | ECS Fargate (`:8080` / `:8081` / `:8082`) |
| Frontend | Amplify |
| Auth / API / BD | Cognito, API Gateway, RDS |
| Kafka / fx-ms / kafka-admin | Local EP5 (`docker/kafka`, `:8083` / `:8084`) |

### Local (desarrollo)

```bash
docker compose -f docker/rabbitmq/docker-compose.yml up -d --wait
docker compose -f docker/kafka/docker-compose.yml up -d
# Rabbit UI: http://localhost:15672 · Kafka UI: http://localhost:8090

cd notificaciones-ms && ./mvnw spring-boot:run   # declara topología Rabbit
cd rabbit-admin-ms && ./mvnw spring-boot:run
cd fx-ms && ./mvnw spring-boot:run
cd kafka-admin-ms && ./mvnw spring-boot:run
cd backend && ./mvnw spring-boot:run
./deploy.sh --config-local --api-local && cd frontend && npm run dev
```

Requisitos: Java 21+, Docker, Node.

### Pruebas

```bash
cd backend && ./mvnw test
cd notificaciones-ms && ./mvnw test
cd rabbit-admin-ms && ./mvnw test
cd fx-ms && ./mvnw -DskipTests package
cd kafka-admin-ms && ./mvnw -DskipTests package
```

## 12. Estructura del repositorio

| Ruta | Contenido |
| --- | --- |
| `backend/` | API presupuestos, JWT, productor Rabbit, cliente fx |
| `frontend/` | SPA React |
| `notificaciones-ms/` | Consumidores Rabbit (notificación, ticket, DLQ) |
| `rabbit-admin-ms/` | API REST de administración RabbitMQ |
| `fx-ms/` | Productor/consumidores Kafka + API cotizaciones |
| `kafka-admin-ms/` | API REST de tópicos Kafka |
| `docker/rabbitmq/` | Compose cluster 3 nodos |
| `docker/kafka/` | Compose ZK + Kafka + Kafka UI |
| `terraform/` | Cognito, API GW, ECS, RDS, EC2 Rabbit, Amplify |
| `scripts/` | Publicación ECS / MS |

## 13. CI/CD

| Workflow | Propósito |
| --- | --- |
| `frontend_compile.yml` | Build / tests del frontend |
| `frontend_deploy.yml` | Despliegue Amplify |
| `backend_compile.yml` | `verify` del backend |
| `backend_deploy.yml` | Imagen y servicio ECS del backend |
| `microservicios_compile.yml` | Compilación de MS (Rabbit + Kafka) |
| `user_token_ms_deploy.yml` | Lambda pre-token Cognito |

Tras un lab Academy nuevo, actualizar credenciales AWS y, si cambió la IP del backend, reapuntar la integración del API Gateway.
