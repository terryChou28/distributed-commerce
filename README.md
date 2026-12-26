# DevSupply

A full-stack e-commerce application for developer and workstation essentials, built around reliable order processing, concurrent inventory management, and AI-assisted product discovery.

## Demo

![DevSupply storefront](docs/images/devsupply-storefront.jpg)

### Application Walkthrough

https://github.com/user-attachments/assets/471fb1f6-20bc-434c-9ab8-c3860c0b3ecc

## Features

- **Transactional checkout:** Prevents inventory overselling using PostgreSQL row-level locking and atomic transactions.
- **Asynchronous order processing:** Uses AWS SQS and the transactional outbox pattern for reliable message delivery.
- **Idempotency:** Prevents duplicate orders and repeated fulfillment when requests or messages are retried.
- **Redis caching:** Caches product metadata while keeping inventory consistent with the database.
- **AI shopping assistant:** Uses Llama 3.2 through Ollama to recommend available products based on catalog data and user budgets.
- **Authentication:** Secures user accounts and order history with Spring Security and JWT.

## Tech Stack

| Layer | Technologies |
| --- | --- |
| Frontend | React, JavaScript, Vite |
| Backend | Java 17, Spring Boot, REST APIs |
| Database & Cache | PostgreSQL, Redis, Flyway |
| Messaging | AWS SQS, LocalStack |
| AI | Ollama, Llama 3.2, Retrieval-Augmented Generation (RAG) |
| Infrastructure | Docker, Docker Compose, Nginx |
| Testing & CI | JUnit, Mockito, Locust, GitHub Actions |

## Architecture

```mermaid
flowchart TB
    UI["Frontend<br/>React"]

    subgraph Backend["Backend: Spring Boot"]
        API["Controllers"]
        Service["Services"]
        Repo["Repositories"]
        Publisher["Outbox<br/>Publisher"]
        Consumer["Order<br/>Consumer"]
        AI["AI Assistant<br/>RAG"]

        API --> Service
        API --> AI
        Service --> Repo
        AI -->|Retrieve products| Repo
    end

    UI -->|REST API / JWT| API
    Repo --> DB[(PostgreSQL)]
    Service --> Cache[(Redis)]
    AI -->|Prompt and context| LLM["Ollama<br/>Llama 3.2"]
    DB -->|Outbox events| Publisher
    Publisher --> SQS["AWS SQS<br/>Message Queue"]
    SQS --> Consumer
    Consumer -->|Update order| DB
    SQS -->|Retry limit exceeded| DLQ["Dead-Letter<br/>Queue"]
```

### Design Decisions

- PostgreSQL is the source of truth for inventory and orders.
- Redis reduces repeated database reads for product metadata.
- AWS SQS decouples checkout from asynchronous fulfillment.
- The transactional outbox pattern ensures that order creation and event persistence occur within the same database transaction.
- Idempotency protects against duplicate requests and message delivery.
- The dead-letter queue isolates messages that exceed the retry limit.
- The AI assistant uses Retrieval-Augmented Generation (RAG) with keyword-based catalog retrieval and local Llama 3.2 inference through Ollama.

LocalStack emulates AWS SQS during local development. The order publisher and consumer run within the Spring Boot application.
## Getting Started

### Prerequisites

- Docker Desktop
- Git
- Ollama (optional, for the AI assistant)

### 1. Clone the repository

```bash
git clone https://github.com/terryChou28/distributed-commerce.git
cd distributed-commerce
```

### 2. Configure environment variables

Copy `.env.example` to `.env` and configure the database password and JWT signing secret.

```dotenv
DB_PASSWORD=your-local-database-password
JWT_SECRET=your-long-random-signing-secret
CACHE_ENABLED=true
AI_ENABLED=false
OLLAMA_MODEL=llama3.2:3b
```

Keep `.env` local and do not commit credentials to GitHub.

### 3. Start the application

```bash
docker compose up --build -d
```

Open [http://localhost:3000](http://localhost:3000).

Register an account, browse the catalog, and place an order.

No AWS account is required for local development.

### 4. Enable the AI assistant (Optional)

Install [Ollama](https://ollama.com/) and download the model:

```bash
ollama pull llama3.2:3b
```

Ensure Ollama is running, then update `.env`:

```dotenv
AI_ENABLED=true
OLLAMA_MODEL=llama3.2:3b
```

Restart the backend:

```bash
docker compose up -d --force-recreate api
```

Example prompt:

> Recommend a keyboard under $100.

The assistant uses lightweight keyword-based catalog retrieval and local LLM inference. No external AI API key is required.

### 5. Stop the application

```bash
docker compose down
```

Database records are preserved between restarts.

## Testing

The automated test suite covers:

- Concurrent inventory updates and overselling prevention
- Duplicate checkout requests
- Transaction rollback
- Repeated message processing
- Authentication and order ownership
- Catalog caching
- AI retrieval and response validation

Run the backend tests from the `backend` directory using Java 17 and Maven:

```bash
mvn -Dtest=CommerceOrderTest,CommerceApiTest,CommerceCatalogTest,CommerceChatTest test
```

Locust load tests are provided for API performance evaluation.
