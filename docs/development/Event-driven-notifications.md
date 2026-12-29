<div align="center">

# Event-Driven Microservice Architecture & Apache Kafka Integration Guide
**How WareHub Decouples Asynchronous Services (Email, Audit Logs, Invoices, & Messaging) Using Apache Kafka**

</div>

---

## Table of Contents
* [1. Introduction: Why Build Event-Driven Microservices?](#1-introduction-why-build-event-driven-microservices)
* [2. Theoretical Foundation: How Event-Driven Architecture Works](#2-theoretical-foundation-how-event-driven-architecture-works)
    * [1. Synchronous REST vs. Asynchronous Event Streaming](#1-synchronous-rest-vs-asynchronous-event-streaming)
    * [2. Core Apache Kafka Concepts (Broker, Topic, Producer, Consumer, Offset)](#2-core-apache-kafka-concepts-broker-topic-producer-consumer-offset)
    * [3. Why Apache Kafka Instead of RabbitMQ?](#3-why-apache-kafka-instead-of-rabbitmq)
    * [4. Why Modern Kafka Uses KRaft Mode (No ZooKeeper)](#4-why-modern-kafka-uses-kraft-mode-no-zookeeper)
    * [5. Schema-Tolerant JSON Contracts (`ADD_TYPE_INFO_HEADERS = false`)](#5-schema-tolerant-json-contracts-add_type_info_headers--false)
* [3. Real-Life Analogy: The Warehouse Dispatch Board](#3-real-life-analogy-the-warehouse-dispatch-board)
* [4. Step-by-Step Blueprint: Adding a New Microservice to WareHub](#4-step-by-step-blueprint-adding-a-new-microservice-to-warehub)
    * [Step 1: Provision Apache Kafka in `docker-compose.yml`](#step-1-provision-apache-kafka-in-docker-composeyml)
    * [Step 2: Configure the Kafka Producer in Core `backend`](#step-2-configure-the-kafka-producer-in-core-backend)
    * [Step 3: Scaffold the New Microservice Folder Outside `backend/`](#step-3-scaffold-the-new-microservice-folder-outside-backend)
    * [Step 4: Build the Kafka Consumer & Business Logic](#step-4-build-the-kafka-consumer--business-logic)
    * [Step 5: Containerize & Wire the Microservice in `docker-compose.yml`](#step-5-containerize--wire-the-microservice-in-docker-composeyml)
* [5. Concrete Example: Implementing the Email Notification Service](#5-concrete-example-implementing-the-email-notification-service)
    * [1. What Goes Inside `backend/` (Producer Side)](#1-what-goes-inside-backend-producer-side)
    * [2. What Goes Inside `notification-service/` (Consumer Side)](#2-what-goes-inside-notification-service-consumer-side)
    * [3. How Both Connect in `docker-compose.yml`](#3-how-both-connect-in-docker-composeyml)
    * [4. Diagram Summary on How All Microservices Communicate Between Each Other](#4-diagram-summary-on-how-all-microservices-communicate-between-each-other)
* [6. Local Development vs. Docker Production Runbook](#6-local-development-vs-docker-production-runbook)

---

## 1. Introduction: Why Build Event-Driven Microservices?

When an enterprise system grows beyond basic `CRUD` operations, a single action in the core application often triggers multiple downstream tasks:
* **User Registration / Password Reset** -> Sends a verification or reset **Email**.
* **Inbound / Outbound Stock Movement** -> Writes an immutable **Audit Log**, generates a PDF **Invoice**, and pushes an **Alert Message** to a warehouse manager.

If the core `backend` executes all of these synchronously inside a single HTTP request:
1. **High Latency:** The user waits seconds for slow external tasks (SMTP servers, PDF rendering, third-party webhooks) to finish before receiving a response.
2. **Cascading Failures:** If a secondary feature (like invoice generation or email delivery) crashes, the primary warehouse transaction fails with `500 Internal Server Error`.
3. **Tight Coupling:** Modifying or scaling one background task requires rebuilding and redeploying the entire core application.

WareHub solves this using a **Monorepo, Multi-Service Event-Driven Architecture**: `backend` publishes lightweight domain events to **Apache Kafka**, and independent Spring Boot microservices consume those events asynchronously in their own isolated Docker containers.

---

## 2. Theoretical Foundation: How Event-Driven Architecture Works

### 1. Synchronous REST vs. Asynchronous Event Streaming

| Dimension | Synchronous REST (`backend` -> `other-service`) | Asynchronous Event-Driven (`backend` -> `Kafka` -> `other-service`) |
| :------------------- | :---------------------------------------------------------------------------------------------------- | :--------------------------------------------------------------------------------------------------------------------------------- |
| **Service Coupling** | `backend` must know every downstream service's URL and wait for each HTTP call to finish. | `backend` publishes an event once to Kafka and does not know or care which microservices consume it. |
| **User Latency** | User waits for the slowest downstream operation (`1,000–3,000 ms`). | User gets an immediate response as soon as Kafka acknowledges the event (`< 5 ms`). |
| **Fault Tolerance** | If a secondary service crashes or restarts, the message is lost unless manual retry queues are built. | Kafka persists events on disk; once the consumer restarts, it automatically replays unread events from its last committed offset. |
| **Extensibility** | Adding a new consumer (e.g., Audit Log or Invoice service) requires modifying `backend`. | New microservices subscribe to the same topic with a unique `groupId` with **zero changes** to `backend`. |

---

### 2. Core Apache Kafka Concepts (Broker, Topic, Producer, Consumer, Offset)
1. **Kafka Broker (`warehub_kafka`):** The messaging server that receives, stores, and serves event streams.
2. **Topic (`warehub-notifications`):** A named, append-only log category where events are published (similar to a folder or table for domain events).
3. **Producer (`backend`):** Any application that serializes an object into JSON and publishes it to a Kafka topic using `KafkaTemplate.send(topic, key, event)`. Using a business key (`user.getEmail()` or `sku`) guarantees chronological ordering per entity.
4. **Consumer & Consumer Group (`notification-service` / `warehub-notification-group`):** Listens via `@KafkaListener(topics = "...", groupId = "...")`. Scaling a microservice to multiple replicas under the same `groupId` automatically load-balances partitions so no event is processed twice.
5. **Offset & `auto-offset-reset=earliest`:** Every message in a partition receives a sequential ID (**offset**). Setting `auto-offset-reset=earliest` ensures a newly deployed consumer group processes pending events already waiting in the topic rather than skipping them.

---

### 3. Why Apache Kafka Instead of RabbitMQ?

| Architectural Dimension | Apache Kafka (Chosen for WareHub) | RabbitMQ (Traditional Message Queue) |
| :--- | :--- | :--- |
| **Core Architecture** | **Distributed Append-Only Event Log:** Messages remain persisted on disk for a retention window (e.g., 7 days) even *after* being read. | **Smart Broker / Transient Queue:** Messages are deleted immediately once the consumer acknowledges (`ACK`) receipt. |
| **Multi-Consumer Fan-Out & Replay** | **Native Pub/Sub Fan-Out:** Multiple independent services (`notification-service`, `audit-service`, `invoice-service`) can each read the exact same events independently using separate `groupId`s—and replay past events from offset `0`. | **One-Queue-Per-Consumer:** Replicating the same event to multiple services requires duplicate exchanges, bindings, and queues; consumed messages cannot be replayed. |
| **Ordering Guarantees** | **Strict Per-Key Partition Ordering:** Events sharing the same key (`email` or `sku`) are guaranteed to arrive in exact chronological order. | Ordering is only guaranteed on a single queue with a single consumer. |
| **Throughput & Scalability** | Built for high-throughput sequential disk I/O (`100,000+ msg/sec`) and horizontal partition scaling as warehouse stock movements grow. | Optimized for complex per-message routing rules rather than durable event streams. |

---

### 4. Why Modern Kafka Uses KRaft Mode (No ZooKeeper)
Historically, Apache Kafka required a separate **Apache ZooKeeper** cluster to manage broker metadata and leader elections—doubling container memory and operational overhead. WareHub runs **Apache Kafka 3.8.0 in KRaft (Kafka Raft) mode** (`KAFKA_PROCESS_ROLES: broker,controller`), allowing a single lightweight container to act as both broker and metadata controller without ZooKeeper.

---

### 5. Schema-Tolerant JSON Contracts (`ADD_TYPE_INFO_HEADERS = false`)
Because `backend` (`com.fikrie.warehub.datatransferobject.*`) and downstream microservices (`com.fikrie.notification.dto.*`) live in separate Java packages, Spring Kafka's default `__TypeId__` class-name header would trigger `ClassNotFoundException` on the consumer. Setting `JacksonJsonSerializer.ADD_TYPE_INFO_HEADERS = false` on the producer and `spring.json.value.default.type` on the consumer decouples services into a pure, language-agnostic JSON contract.

## 3. Real-Life Analogy: The Warehouse Dispatch Board

Imagine a busy warehouse supervisor managing floor operations:
* **Without Kafka (Synchronous):** Whenever a pallet arrives, the supervisor stops floor operations, walks to the office, dials the carrier, prints a paper invoice, and files a logbook entry manually before helping the next worker.
* **With Apache Kafka (Event-Driven):** The supervisor writes one standardized dispatch slip (`Event`) and pins it onto the **Central Dispatch Board (Kafka Topic)** in 2 seconds, then immediately returns to the floor. Three independent specialists—the **Mailroom Clerk (`notification-service`)**, the **Compliance Officer (`audit-service`)**, and the **Billing Clerk (`invoice-service`)**—each read the dispatch board at their own pace. Even if one clerk steps away for 10 minutes, the slips remain pinned safely on the board until every clerk processes their copy.

---

## 4. Step-by-Step Blueprint: Adding a New Microservice to WareHub

Whenever you want to add **any** asynchronous microservice (Email, Audit Log, Invoice Generator, or Messaging), follow these 5 standard steps:

### Step 1: Provision Apache Kafka in docker-compose.yml

   * Ensure the kafka broker service is defined in the root docker-compose.yml with a healthcheck so producers and consumers wait until Kafka is ready:
   ```yaml
      kafka:
        image: apache/kafka:3.8.0
        container_name: warehub_kafka
        ports:
          - "9092:9092"
        environment:
          KAFKA_NODE_ID: 1
          KAFKA_PROCESS_ROLES: broker,controller
          KAFKA_LISTENERS: PLAINTEXT://:9092,CONTROLLER://:9093
          KAFKA_LISTENER_SECURITY_PROTOCOL_MAP: CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT
          KAFKA_ADVERTISED_LISTENERS: PLAINTEXT://kafka:9092
          KAFKA_CONTROLLER_LISTENER_NAMES: CONTROLLER
          KAFKA_CONTROLLER_QUORUM_VOTERS: 1@kafka:9093
          KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: 1
          KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR: 1
          KAFKA_TRANSACTION_STATE_LOG_MIN_ISR: 1
          KAFKA_AUTO_CREATE_TOPICS_ENABLE: "true"
        healthcheck:
          test: ["CMD-SHELL", "/opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list || exit 1"]
          interval: 10s
          timeout: 5s
          retries: 5
   ```

### Step 2: Configure the Kafka Producer in Core backend

   1. Dependency (backend/fikrie/pom.xml): Include `spring-boot-starter-kafka`.
   2. Event DTO (datatransferobject/): Define a clean JSON payload class (e.g., NotificationEvent or WarehouseEvent) containing `eventId`, `eventType`, `timestamp`, and `domain` fields.
   3. Producer Config (config/KafkaProducerConfig.java): Register a ProducerFactory and `KafkaTemplate<String, YourEvent>` using `StringSerializer (key)` and `JacksonJsonSerializer (value)` with `ADD_TYPE_INFO_HEADERS = false`.
   4. Publish from Service Layer: Inject KafkaTemplate into your `@Service` class and call:
   ```java
    kafkaTemplate.send("topic-name", partitionKey, eventObject);
   ```

### Step 3: Scaffold the New Microservice Folder Outside backend/ 
   * Create a dedicated sibling directory at the repository root—outside backend/, yet inside WarehouseInventoryManager/—so it builds as an independent Maven application:
   ```text
        WarehouseInventoryManager/
        ├── backend/                  <-- Core REST API & Kafka Producer (Port 8080)
        ├── frontend/                 <-- React UI (Port 80 / 5173)
        ├── notification-service/     <-- Microservice #1: Email Delivery (Port 8081)
        ├── audit-service/            <-- Future Microservice #2: Audit Trail (Port 8082)
        ├── invoice-service/          <-- Future Microservice #3: PDF Invoices (Port 8083)
        ├── scripts/
        ├── docs/
        └── docker-compose.yml
   ```
   * Inside the new microservice folder, create:
       1. pom.xml: Inherit spring-boot-starter-parent (4.0.3), set <java.version>17</java.version>, and include spring-boot-starter-webmvc, spring-boot-starter-kafka, lombok, and only the specific starter needed for that service (e.g., spring-boot-starter-mail for email, spring-boot-starter-data-jpa for audit DB, or OpenPDF for invoices).
       2. src/main/resources/application.properties: Assign a unique server.port (e.g., 8081, 8082) and configure `JacksonJsonDeserializer` with a unique `spring.kafka.consumer.group-id`.

### Step 4: Build the Kafka Consumer & Business Logic

   * Inside <service-name>/src/main/java/com/fikrie/<service>/:
       1. <Service>Application.java: Standard @SpringBootApplication entry point.
       2. dto/<Event>.java: Mirror the JSON fields published by backend.
       3. service/<Event>Consumer.java: Annotate a handler method with @KafkaListener(topics = "<topic-name>", groupId = "<unique-group-id>"). If processing fails (e.g., external API timeout), throw a RuntimeException so Spring Kafka retries delivery automatically.

### Step 5: Containerize & Wire the Microservice in docker-compose.yml

   1. Create a multi-stage Dockerfile inside <service-name>/Dockerfile (maven:3.9.9-eclipse-temurin-17 build stage -> eclipse-temurin:17-jre-alpine runtime stage).
   2. Add the service block to docker-compose.yml with depends_on: kafka: condition: service_healthy and pass SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092.

---

## 5. Concrete Example: Implementing the Email Notification Service

Here is how the 5-step blueprint above was applied to build WareHub's Email Notification Microservice (notification-service) for password resets and future alerts:

### 1. What Goes Inside backend/ (Producer Side)

   * Security & Token Storage (Users.java & UserService.java):
	 * When a user requests a password reset (POST `/forgot-password`), `UserService.initiatePasswordReset(email)` generates a single-use UUID `resetToken` with a 15-minute `resetTokenExpiry (Date)`, saves it to MySQL, and always returns a generic 200 OK message to prevent email enumeration. 
     * Publishing to Kafka (UserService.java):
     ```java
        NotificationEvent event = NotificationEvent.builder()
        .eventId(UUID.randomUUID().toString())
        .eventType("PASSWORD_RESET")
        .recipientEmail(user.getEmail())
        .recipientName(user.getUsername())
        .subject("WareHub — Password Reset Request")
        .templateData(Map.of(
                "resetLink", frontendUrl + "/reset-password?token=" + token,
                "expiryMinutes", "15"
        ))
        .timestamp(Instant.now())
        .build();

        kafkaTemplate.send("warehub-notifications", user.getEmail(), event);
     ```
   * Password Rules (PasswordVerifier.java): Validates length >= 6 and at least 1 special character ([^a-zA-Z0-9]) across registration, profile password updates, and POST /reset-password/confirm.

### 2. What Goes Inside notification-service/ (Consumer Side)

   * notification-service/pom.xml: Standalone Maven project (artifactId: notification-service) with spring-boot-starter-kafka and spring-boot-starter-mail (zero MySQL or PostgreSQL dependencies). 
   * NotificationConsumer.java: Listens on topic warehub-notifications (groupId = "warehub-notification-group"), delegates HTML formatting to EmailTemplateService (which switches on eventType: "PASSWORD_RESET", "INBOUND_REGISTERED", "OUTBOUND_REGISTERED", "LEAVE_APPLIED"), and sends MIME emails via JavaMailSender. 
   * Local SMTP Capture (mailpit): In docker-compose.yml, mailpit (axllent/mailpit:latest) captures SMTP traffic on port 1025 and displays rendered HTML emails in a web inbox at http://localhost:8025 without sending external emails during local testing.

### 3. How Both Connect in docker-compose.yml

   ```yaml
      notification-service:
        build:
          context: ./notification-service
          dockerfile: Dockerfile
        container_name: warehub_notification_service
        restart: always
        ports:
          - "8081:8081"
        depends_on:
          kafka:
            condition: service_healthy
          mailpit:
            condition: service_started
        environment:
          - TZ=Asia/Kuala_Lumpur
          - SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:9092
          - MAIL_HOST=${MAIL_HOST:-mailpit}
          - MAIL_PORT=${MAIL_PORT:-1025}
          - MAIL_USERNAME=${MAIL_USERNAME:-}
          - MAIL_PASSWORD=${MAIL_PASSWORD:-}
          - MAIL_SMTP_AUTH=${MAIL_SMTP_AUTH:-false}
          - MAIL_SMTP_STARTTLS=${MAIL_SMTP_STARTTLS:-false}
          - MAIL_FROM=${MAIL_FROM:-noreply@warehub.local}
   ```
   * How future microservices follow the exact same pattern: To add audit-service (:8082) or invoice-service (:8083) later, simply copy the notification-service/ folder structure, swap spring-boot-starter-mail for that service's dependency, set a new group-id in application.properties, and add a matching service block in docker-compose.yml.

### 4. Diagram Summary on how all microservices communicate between each other

```mermaid
requirementDiagram

    requirement core_event_publishing {
        id: REQ01
        text: "Publish domain events asynchronously without blocking REST APIs"
        risk: low
        verifymethod: test
    }

    functionalRequirement password_reset_security {
        id: REQ02
        text: "Generate single use UUID reset tokens with 15 min TTL"
        risk: high
        verifymethod: test
    }

    functionalRequirement schema_decoupling {
        id: REQ03
        text: "Serialize Kafka payloads as package agnostic JSON"
        risk: medium
        verifymethod: inspection
    }

    functionalRequirement email_notification_svc {
        id: REQ04
        text: "Consume notification events and send HTML emails via SMTP"
        risk: low
        verifymethod: demonstration
    }

    functionalRequirement audit_log_svc {
        id: REQ05
        text: "Consume inventory and auth events into an immutable audit log"
        risk: medium
        verifymethod: analysis
    }

    functionalRequirement invoice_generation_svc {
        id: REQ06
        text: "Generate PDF invoices asynchronously on outbound events"
        risk: low
        verifymethod: demonstration
    }

    functionalRequirement internal_messaging_svc {
        id: REQ07
        text: "Deliver real time manager approval alerts and stock warnings"
        risk: low
        verifymethod: demonstration
    }

    performanceRequirement fault_tolerance_replay {
        id: REQ08
        text: "Retain events in Kafka log so offline consumers replay missed messages"
        risk: medium
        verifymethod: test
    }

    element warehub_backend {
        type: "Spring Boot Core API 8080"
    }

    element apache_kafka {
        type: "Kafka KRaft Broker 9092"
    }

    element notification_service {
        type: "Spring Boot Microservice 8081"
    }

    element audit_service {
        type: "Future Microservice 8082"
    }

    element invoice_service {
        type: "Future Microservice 8083"
    }

    element messaging_service {
        type: "Future Microservice 8084"
    }

    warehub_backend - satisfies -> core_event_publishing
    warehub_backend - satisfies -> password_reset_security
    warehub_backend - satisfies -> schema_decoupling

    apache_kafka - satisfies -> fault_tolerance_replay
    apache_kafka - traces -> core_event_publishing

    notification_service - satisfies -> email_notification_svc
    notification_service - derives -> schema_decoupling

    audit_service - satisfies -> audit_log_svc
    audit_service - derives -> fault_tolerance_replay

    invoice_service - satisfies -> invoice_generation_svc
    messaging_service - satisfies -> internal_messaging_svc

```

---

## 6. Local Development vs. Docker Production Runbook

   1. Full Docker Compose Stack (Recommended)
       ```bash
            # Build and start all services (frontend, backend, notification-service, kafka, mailpit, redis, dbs)
            docker-compose up -d --build
       ```
       * Frontend Application: `http://localhost` (Port 80)
       * Mailpit Local Web Inbox: `http://localhost:8025`

   2. Switching to Production SMTP on AWS (Gmail / AWS SES)
       * Update your production `.env` file on AWS without modifying any Java source code:
       ```env
            MAIL_HOST=smtp.gmail.com
            MAIL_PORT=587
            MAIL_USERNAME=your-email@gmail.com
            MAIL_PASSWORD=your-16-char-app-password
            MAIL_SMTP_AUTH=true
            MAIL_SMTP_STARTTLS=true
            MAIL_FROM=your-email@gmail.com
            FRONTEND_URL=https://your-aws-domain.com
       ```
---