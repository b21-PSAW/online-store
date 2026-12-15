# COMP4348/5348 Group Project

**Enterprise Scale Software Architecture — Semester 2, 2026**  
**Tutorial 02 — Group 04**

## Team

- Yue Wang
- Yanru Hua
- Dorothy Sun
- Feng Guo

## Project Overview

This project is an online store system covering product browsing, order placement, payment, warehouse fulfilment, delivery tracking, customer notifications, and order cancellation.

The Store manages warehouse stock internally, calls Bank over REST, and exchanges delivery and notification messages with DeliveryCo and EmailService through RabbitMQ.

## Local Deployment

```mermaid
flowchart TB
    subgraph Host[Host machine]
        Browser[Browser] --> Frontend[React + Vite :5173] --> Store[Store :8084]
        Bank[Bank :8081]
        DeliveryCo[DeliveryCo :8082]
        EmailService[EmailService :8083]
    end
    subgraph Compose[Docker Compose]
        RabbitMQ[RabbitMQ :5672]
        PostgreSQL[PostgreSQL :5432]
    end
    Store -->|REST| Bank
    Store -->|delivery.requests and email.notifications| RabbitMQ
    RabbitMQ -->|delivery.status| Store
    RabbitMQ -->|delivery.requests| DeliveryCo
    DeliveryCo -->|delivery.status| RabbitMQ
    RabbitMQ -->|email.notifications| EmailService
    Store -->|store_db| PostgreSQL
    Bank -->|bank_db| PostgreSQL
    DeliveryCo -->|deliveryco_db| PostgreSQL
```

Only PostgreSQL and RabbitMQ run in Docker Compose, with persistent volumes for their data. The four Spring Boot services run separately on the host so DeliveryCo or EmailService can be stopped and restarted for the F1 failure demo while the broker, databases and other services remain running.

## Features

- User authentication and product browsing
- Order placement and multi-warehouse fulfilment
- Payment processing
- Delivery requests and tracking
- Customer notifications
- Order cancellation and refunds
- Persistent storage, failure recovery, and event logging

## Architecture Goals

- Clear responsibilities and interfaces between components
- Appropriate synchronous and asynchronous communication
- Consistent handling of orders, payments, and stock
- Reliable operation and recovery from partial failures
- Maintainable, testable components with useful logging

Decision: Warehouse stock stays inside Store so order creation and reservation share one local transaction. Store calls Bank over REST because it needs the payment result before continuing. DeliveryCo and EmailService use RabbitMQ so delivery and notifications do not block order processing.

## Technology Stack

| Area | Choice |
| --- | --- |
| Backend | Java 17, Spring Boot 3.5 (Gradle multi-module) |
| Persistence | PostgreSQL 16 via Spring Data JPA, one database per service |
| Messaging | RabbitMQ 3.13 (Spring AMQP) |
| Sync integration | REST (Store → Bank) |
| Frontend | React + Vite (JavaScript) |
| Local infra | Docker Compose (RabbitMQ + PostgreSQL only) |

## Repository Structure

```text
Tutorial-02-Group-04/
├── store/          # users, products, orders, warehouses & stock, saga orchestration  (port 8084)
├── bank/           # accounts, transfers, refunds                                     (port 8081)
├── deliveryco/     # delivery requests and status updates                             (port 8082)
├── emailservice/   # customer notifications (stateless)                               (port 8083)
├── frontend/
├── infra/          # postgres init script, infra notes
├── docs/
├── compose.yml
└── settings.gradle # includes the four service modules
```

Warehouses are an in-house component of the Store (separate stock records per warehouse), not a separate service.

## Current Project Status

The repository now contains the Store, Bank, DeliveryCo and EmailService applications together with a React + Vite frontend. Cross-service integration and verification work is ongoing.

## Running the Project

Prerequisites: JDK 17 or newer, Docker Desktop, Node.js 22.22.2 or newer in the 22.x line, 24.15.0 or newer in the 24.x line, or 26+, and npm.

Windows users can use `.\gradlew.bat` instead of `./gradlew` in the commands below.

```bash
# 1. Start RabbitMQ + PostgreSQL (creates store_db, bank_db, deliveryco_db on first run)
docker compose up -d

# 2. Build and run all tests (tests use in-memory H2, no Docker needed)
./gradlew build

# 3. Start each service in its own terminal
./gradlew :bank:bootRun
./gradlew :deliveryco:bootRun
./gradlew :emailservice:bootRun
./gradlew :store:bootRun

# 4. Health checks
curl localhost:8084/actuator/health   # store (also 8081 bank, 8082 deliveryco, 8083 email)

# 5. Install frontend dependencies and start the Vite development server
# Install frontend dependencies
npm --prefix frontend ci

# Start React/Vite
npm --prefix frontend run dev
```
Open `http://localhost:<port>` in your browser (default: **http://localhost:5173**).

**Demo account**

- Username: `customer`
- Password: `COMP5348`

The frontend proxies `/api` requests to Store at `http://localhost:8084` by default. Store must be running for login, product browsing and order operations.

RabbitMQ management UI: http://localhost:15672 (admin / admin).
DB and broker settings can be overridden with env vars (`DB_HOST`, `DB_USER`, `DB_PASSWORD`, `RABBITMQ_HOST`, ...).

The frontend is available at http://localhost:5173 by default. During development, Vite proxies `/api` requests to the Store at http://localhost:8084. The seeded demo login is `customer` / `COMP5348`.

To change the frontend port or Store proxy target, copy `frontend/.env.example` to `frontend/.env.local` and set `FRONTEND_PORT` or `STORE_API_URL`. When `FRONTEND_PORT` changes, set the Store's `STORE_TRUSTED_ORIGINS` to the matching browser origin, for example `http://localhost:4173`.

## Notes

- The assignment specification takes precedence if it differs from this README.
- Do not commit passwords, API keys, or other sensitive configuration.

## Commit Authorship

Some commits use different local Git names or email addresses. The first two identities below both belong to Dorothy Sun (`ysun0816`); the last identity belongs to Feng Guo (`fguo0254`):

| Commit author | Group member |
| --- | --- |
| `Dorothy <sunyu@sunyudeMacBook-Air.local>` | Dorothy Sun (`ysun0816`) |
| `Dorothy Sun <ysun0816@uni.sydney.edu.au>` | Dorothy Sun (`ysun0816`) |
| `Felix <subaru3zz@outlook.com>` | Feng Guo (`fguo0254`) |
