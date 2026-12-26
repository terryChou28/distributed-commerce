# Distributed Commerce

A portfolio extension of the Amigoscode full-stack tutorial baseline (commit `765bf5e` in this repository; tutorial checkpoint `607482e`). The original project provides Spring Boot, PostgreSQL, JWT login and React. This branch adds the commerce flow and its reliability tests. The untouched tutorial code and historical deployment examples are retained for reference; no tutorial branding is shown in the new storefront. Check the upstream tutorial license/permissions before making the derivative public or redistributing upstream code.

## MVP

- React catalog, authentication, cart, checkout and order history.
- PostgreSQL transactions: reserve stock across the whole basket, acquire product locks in ID order, and snapshot prices on the order. Roll back all stock changes on any failure.
- Idempotent checkout: a unique customer/request key and canonical basket hash. A retry returns the original order; the same key with other items returns HTTP 409. Checkout authenticates the buyer from JWT rather than trusting a supplied customer ID.
- Transactional outbox: order and pending event commit together. The outbox poller sends order IDs to SQS and marks events published. At-least-once delivery is expected; the worker applies only the conditional PENDING → PROCESSED transition. Double delivery is safe. A crash after publishing can cause duplicates, not a lost event.
- Redis caches catalog metadata for 60 seconds, with database fallback. Stock is read directly from PostgreSQL and **never** derived from cache. SQL row locks, not Redis distributed locks, protect reservations.
- Docker Compose runs the API, Nginx/React, PostgreSQL, Redis and LocalStack SQS with a dead-letter queue. The application is a single Spring Boot deployable with separate publisher/consumer responsibilities, **not independently deployed microservices**.
- Payment, shipping, cancellations and S3 uploads are not implemented. The existing S3 SDK dependency is from the tutorial; product images are not part of this MVP. "Processed" means simulated fulfillment only.

```mermaid
flowchart LR
  UI[React] --> API[Spring Boot REST]
  API --> C[(Redis catalog cache)]
  API -->|Atomic transaction| DB[(PostgreSQL orders / stock / outbox)]
  DB --> Publisher[Outbox publisher]
  Publisher --> Q[AWS SQS / LocalStack]
  Q --> Worker[Idempotent worker]
  Worker --> DB
  Q --> DLQ[Dead-letter queue]
```

## Local demo (Windows PowerShell)

Install Docker Desktop (Compose), then from the repository root:

```powershell
@"
DB_PASSWORD=$([Guid]::NewGuid().ToString("N"))
JWT_SECRET=$([Guid]::NewGuid().ToString("N"))$([Guid]::NewGuid().ToString("N"))
CACHE_ENABLED=true
"@ | Set-Content -Encoding ascii .env
docker compose up --build -d
docker compose logs -f api
```

Only create the .env once; do not replace the database password on an existing volume. Open **http://localhost:3000**, register a demo account and place an order. The catalog is seeded by Flyway. Use the order history to see the asynchronous status update. Containers bind to localhost; no real AWS account or credentials are needed. Do not use production data.

```powershell
docker compose down
```

To reset **only this project's demo database**, if you intentionally want to erase your orders and accounts: `docker compose down -v`.

The Docker stack uses a new named volume rather than overwriting the tutorial database. If you deliberately migrate an old database with duplicate customer emails, resolve duplicates before applying V2's unique constraint. The original customer management routes are disabled to protect user data; existing tutorial CRUD journey tests for those routes are not a contract for this commerce application.

### Development without containers for API/UI

With a PostgreSQL database at port 5332 and your .env secrets exported as `SPRING_DATASOURCE_PASSWORD` and `JWT_SECRET`, use JDK 17 or 21 and Maven:

```powershell
cd backend
mvn spring-boot:run
```

In another terminal:

```powershell
cd frontend/react
npm ci
npm run dev
```

Visit http://localhost:5173. Cache and queue are disabled by default outside Compose. Set the Redis and SQS configuration explicitly to exercise them; without the queue, orders remain PENDING safely in the outbox. An absent JWT secret generates an ephemeral signing key; set a stable random secret for multi-instance deployments.

## Test and benchmark

```powershell
cd backend
mvn -Dtest=CommerceOrderTest,CommerceApiTest test
cd ../frontend/react
npm ci
npm run build
```

The local concurrency tests use H2 in PostgreSQL compatibility mode and the same SQL migrations. HTTP tests exercise registration/login, authentication requirements, order ownership and idempotent checkout. CI also configures a disposable PostgreSQL service for the order tests. Configure COMMERCE_TEST_DB_URL, COMMERCE_TEST_DB_USER, and COMMERCE_TEST_DB_PASSWORD only against an empty test database to execute the order tests on PostgreSQL.

The suite tests 40 competing purchase attempts through 12 worker threads for five units (exactly five orders), 16 retry requests through eight worker threads (one order), rollback, order ownership, duplicate fulfillment, and input normalization. This is a correctness test, not a throughput measurement.

For an actual benchmark (requires the running stack, and Locust installed):

```powershell
python -m pip install locust
locust -f load-tests/locustfile.py --host http://localhost:8080 --headless -u 50 -r 5 -t 60s --csv cache-on
```

Benchmark twice with identical data/users and duration, and compare the GET catalog p95 and requests/second. To disable Redis set CACHE_ENABLED=false in .env and run `docker compose up -d --force-recreate api`. Use a warm-up run, multiple repeat runs, and keep both raw CSV files. By default, the benchmark is catalog/stock reads; set LOAD_TOKEN only on a disposable demo database to include checkout and retry requests. Expected out-of-stock responses are treated as valid business rejections, not successful purchases. Measure successful orders separately. Never load test a production service or shared account without authorization.

## AWS EC2 (optional, not yet deployed)

The local stack intentionally doesn't create any cloud resources. The separate `compose.aws.yml` is an EC2 demo configuration using real AWS SQS, not LocalStack.

1. Verify AWS credits, region pricing and budget alerts first. Create a small EC2 Linux instance with Docker Compose, and an IAM instance role restricted to the chosen order queue's SendMessage, ReceiveMessage and DeleteMessage actions. Do not store AWS keys in Git. Enable IMDSv2; containers may require a metadata response hop limit of 2 to use the instance profile.
2. Create a standard SQS queue and a dead-letter queue in that region, configure the source queue's redrive policy, then copy its Queue URL. Set AWS_REGION and ORDER_QUEUE_URL in the server's private .env along with DB_PASSWORD and JWT_SECRET. Do not enable SQS_ENDPOINT.
3. On the instance run `docker compose -f compose.aws.yml up --build -d`. Use SSH port forwarding to demonstrate the app (e.g. `ssh -L 3000:127.0.0.1:3000 user@instance`); leave the DB, Redis and API off the public network. Do not expose the demo to the internet without patching tutorial-era dependencies, implementing HTTPS, rate limiting and appropriate operational controls. No RDS, ECS, NAT gateway or load balancer is required for this demo.
4. Stop and clean up AWS resources after testing; stopping an instance alone does not necessarily end all storage/IP costs.

No real AWS deployment, Redis/SQS container integration, load-test throughput or latency improvement is claimed until verified. This repository preserves the original tutorial's older dependency versions; review and upgrade them before any public deployment.

### Verification of this branch

In the development workspace the 8 new JUnit tests passed (H2 compatibility mode, including Spring MockMvc API tests), and the React production build passed. Docker was unavailable, so full PostgreSQL/Redis/LocalStack Compose integration, actual EC2/SQS deployment and performance benchmarks still need to be run. CI on PostgreSQL has been configured but not executed. The pre-existing tutorial tests are retained; the new commerce CI selects the two commerce test classes.
