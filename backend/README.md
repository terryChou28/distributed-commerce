# Distributed Commerce

A full-stack e-commerce application designed to handle concurrent inventory updates, prevent duplicate orders, and process orders asynchronously using a message queue.

Built with Java, Spring Boot, React, PostgreSQL, Redis, AWS SQS, and Docker.

## Demo

<!-- Drag and drop your MP4 screen recording here using the GitHub editor. -->

## Features

- Product browsing, shopping cart, checkout, and order history.
- Secure user authentication using Spring Security and JWT.
- Transactional inventory updates to prevent overselling under concurrent requests.
- Idempotent checkout to prevent duplicate orders when requests are retried.
- Asynchronous order processing using AWS SQS and the transactional outbox pattern.
- Redis caching for product data, with PostgreSQL as the source of truth.

## Architecture

```mermaid
flowchart LR
    UI[React] -->|REST API / JWT| API[Spring Boot API]
    subgraph Backend [Spring Boot Application]
        API
        Publisher[Outbox Publisher]
        Consumer[Order Consumer]
    end
    API --> Redis[(Redis)]
    API --> DB[(PostgreSQL)]
    DB --> Publisher
    Publisher --> SQS[AWS SQS / LocalStack]
    SQS --> Consumer
    Consumer --> DB
    SQS --> DLQ[Dead-Letter Queue]
```

### Design Decisions

- **Concurrency:** PostgreSQL row-level locking ensures that simultaneous checkout requests cannot oversell inventory.
- **Data consistency:** Inventory updates, order creation, and outbox events are committed within the same database transaction.
- **Idempotency:** Customer-scoped request keys prevent duplicate orders and allow safe retries.
- **Asynchronous processing:** SQS separates order creation from fulfillment, allowing orders to be processed independently.
- **Caching:** Redis reduces repeated product-data queries, while live inventory remains authoritative in PostgreSQL.

## Tech Stack

| Category | Technologies |
| --- | --- |
| Frontend | React, JavaScript, Vite |
| Backend | Java 17, Spring Boot, REST APIs, Spring Security, JWT |
| Database | PostgreSQL, JPA, Spring JDBC, Flyway |
| Caching | Redis |
| Messaging | AWS SQS, LocalStack |
| Infrastructure | Docker, Docker Compose, Nginx |
| Testing & CI | JUnit, MockMvc, Locust, GitHub Actions |

## Testing and Results

| Test Scenario | Result |
| --- | --- |
| 40 competing checkout requests for 5 available units | 5 orders, zero overselling |
| 16 concurrent requests with the same idempotency key | One order created |
| Insufficient inventory | Transaction rolled back |
| Duplicate SQS message processing | One fulfillment state transition |

## Testing

Automated tests cover concurrent checkout, inventory
consistency, idempotency, duplicate message processing,
and authorization.

Run the commerce tests using Java 17 and Maven:

```bash
cd backend
mvn -Dtest=CommerceOrderTest,CommerceApiTest test
```

All 8 commerce tests passed using H2 in PostgreSQL
compatibility mode.

## Getting Started

### Prerequisites

- Git
- Docker Desktop

### Setup

1. Clone the repository.

```bash
git clone https://github.com/terryChou28/distributed-commerce.git
cd distributed-commerce
```

2. Copy `.env.example` to `.env`. Set `DB_PASSWORD`
   and a random `JWT_SECRET` of at least 32 bytes.

3. Start the application.

```bash
docker compose up --build -d
```

4. Open http://localhost:3000.

No AWS account is required. LocalStack emulates AWS SQS
for local development.

To stop the application:

```bash
docker compose down
```

## Project Structure

```text
distributed-commerce/
├── backend/          # Spring Boot REST API
├── frontend/react/   # React application
├── load-tests/       # Locust performance tests
├── scripts/          # LocalStack initialization
├── .github/          # CI workflows
└── docker-compose.yml
```
