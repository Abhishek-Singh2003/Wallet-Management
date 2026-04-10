# 🏗️ Architecture — Wallet Service

## Table of Contents

- [System Overview](#system-overview)
- [Request Flow](#request-flow)
- [Layer Responsibilities](#layer-responsibilities)
- [Concurrency Model](#concurrency-model)
- [Transaction Management](#transaction-management)
- [Database Schema](#database-schema)
- [Error Handling Pipeline](#error-handling-pipeline)

---

## System Overview

```
┌─────────────────────────────────────────────────────────────────┐
│                        HTTP Client                              │
│              (Browser / Postman / Mobile App)                   │
└──────────────────────────┬──────────────────────────────────────┘
                           │ HTTP Request
                           ▼
┌─────────────────────────────────────────────────────────────────┐
│                    Spring Boot Application                       │
│                                                                 │
│  ┌──────────────────────────────────────────────────────────┐  │
│  │                  Controller Layer                         │  │
│  │  WalletController          WalletOperationController      │  │
│  │  @RestController           @RestController                │  │
│  │  @Valid input              @Valid input                   │  │
│  └────────────────────────┬─────────────────────────────────┘  │
│                           │ Calls service interface             │
│  ┌────────────────────────▼─────────────────────────────────┐  │
│  │                   Service Layer                           │  │
│  │              WalletServiceImpl                            │  │
│  │  @Transactional(readOnly=true) — class default            │  │
│  │  @Transactional(isolation=READ_COMMITTED) — writes        │  │
│  │  Pessimistic lock → validate → mutate → persist           │  │
│  └────────────────────────┬─────────────────────────────────┘  │
│                           │ JPA calls                           │
│  ┌────────────────────────▼─────────────────────────────────┐  │
│  │                 Repository Layer                          │  │
│  │  WalletRepository          TransactionRepository          │  │
│  │  findByIdWithLock()        findByWalletId()               │  │
│  │  @Lock(PESSIMISTIC_WRITE)  existsByWalletIdAndReferenceId │  │
│  └────────────────────────┬─────────────────────────────────┘  │
│                           │ JDBC / HikariCP                     │
└───────────────────────────┼─────────────────────────────────────┘
                            │
                            ▼
┌─────────────────────────────────────────────────────────────────┐
│                      PostgreSQL 16                               │
│                                                                 │
│   wallets table                  transactions table             │
│   ─────────────                  ────────────────               │
│   id (UUID PK)                   id (UUID PK)                   │
│   owner_id (UUID UNIQUE)         wallet_id (FK → wallets)       │
│   balance (NUMERIC 19,4)         type (DEPOSIT|WITHDRAW)        │
│   currency (CHAR 3)              amount (NUMERIC 19,4)          │
│   status (ACTIVE|SUSPENDED|…)    balance_after (NUMERIC 19,4)   │
│   version (BIGINT)               reference_id (VARCHAR 100)     │
│   created_at (TIMESTAMPTZ)       description (VARCHAR 255)      │
│   updated_at (TIMESTAMPTZ)       created_at (TIMESTAMPTZ)       │
└─────────────────────────────────────────────────────────────────┘
```

---

## Request Flow

### Deposit / Withdraw (Write Path)

```
Client
  │
  │  POST /api/v1/wallets/{id}/deposit
  │  Body: { "amount": 500, "description": "salary", "referenceId": "ref-001" }
  │
  ▼
WalletController.deposit()
  │  @Valid — Jakarta Bean Validation runs here
  │  Rejects: amount ≤ 0, missing description, referenceId > 100 chars
  │
  ▼
WalletServiceImpl.deposit()
  │
  ├─ 1. validateAmount()
  │     Throws IllegalArgumentException if amount ≤ 0
  │
  ├─ 2. lockedWallet(walletId)
  │     Issues: SELECT * FROM wallets WHERE id = ? FOR UPDATE
  │     ─────────────────────────────────────────────────────
  │     All concurrent threads for the SAME walletId block here.
  │     PostgreSQL queues them. Only one proceeds at a time.
  │     ─────────────────────────────────────────────────────
  │     Throws ResourceNotFoundException if wallet does not exist
  │
  ├─ 3. assertWalletActive()
  │     Throws WalletNotActiveException if status ≠ ACTIVE
  │
  ├─ 4. checkIdempotency()
  │     If referenceId provided: SELECT EXISTS(... WHERE wallet_id=? AND reference_id=?)
  │     Throws DuplicateTransactionException if already processed
  │
  ├─ 5. Compute new balance
  │     newBalance = wallet.balance + amount
  │
  ├─ 6. wallet.setBalance(newBalance)
  │     Hibernate dirty-checks this change
  │
  ├─ 7. walletRepository.save(wallet)
  │     Issues: UPDATE wallets SET balance=?, version=version+1 WHERE id=? AND version=?
  │     The version check is the optimistic lock safety net
  │
  ├─ 8. transactionRepository.save(tx)
  │     Inserts immutable ledger record
  │
  └─ 9. COMMIT
        FOR UPDATE lock is released here
        Next queued thread acquires the lock and proceeds
  │
  ▼
TransactionResponse → 200 OK
```

### Balance Read (Read Path)

```
Client
  │
  │  GET /api/v1/wallets/{id}/balance
  │
  ▼
WalletController.getBalance()
  │
  ▼
WalletServiceImpl.getBalance()
  │  @Transactional(readOnly = true) — no lock acquired
  │  Hibernate uses a read-only session (no dirty checking)
  │
  ├─ walletRepository.findById(id)
  │  Issues: SELECT * FROM wallets WHERE id = ?
  │  No FOR UPDATE — safe for high-frequency polling
  │
  └─ Returns BalanceResponse(walletId, balance, currency)
  │
  ▼
BalanceResponse → 200 OK
```

---

## Layer Responsibilities

### Controller Layer
- Maps HTTP requests to service calls
- Applies `@Valid` for input validation — rejects bad requests before they reach the service
- Maps service results to HTTP responses with correct status codes
- Contains **zero business logic** — pure HTTP translation

### Service Layer
- Owns all business logic and transaction boundaries
- Acquires pessimistic locks for write operations
- Enforces business rules: wallet must be ACTIVE, balance must be sufficient
- Checks idempotency before processing
- Logs all write operations for audit trail

### Repository Layer
- Provides data access via Spring Data JPA
- `findByIdWithLock` — the only method that issues `SELECT … FOR UPDATE`
- `existsByWalletIdAndReferenceId` — fast idempotency check using the partial unique index

### Entity Layer
- `Wallet` — mutable aggregate root; carries `@Version` for optimistic locking
- `Transaction` — immutable ledger entry; `@PrePersist` sets `createdAt`, no `@PreUpdate`

---

## Concurrency Model

### The Problem

Without locking, two concurrent withdrawals of $100 from a $150 wallet can both read the balance as $150, both pass the balance check, and both commit — resulting in a balance of $50 instead of $50 (one should have failed). This is the **lost update** anomaly.

### Solution: Two-Layer Defence

```
Concurrent requests for wallet W:

Thread A (withdraw $100)  ──┐
Thread B (withdraw $100)  ──┤
Thread C (deposit $200)   ──┘
                             │
                             ▼
                    ┌─────────────────┐
                    │  PostgreSQL     │
                    │  Row Lock Queue │
                    │  for wallet W   │
                    └────────┬────────┘
                             │
              ┌──────────────┼──────────────┐
              │              │              │
              ▼              ▼              ▼
           Thread A       Thread B       Thread C
           (first)        (waits)        (waits)
              │
              │  balance = 150
              │  150 >= 100 ✓
              │  balance = 50
              │  COMMIT + release lock
              │
                           ▼
                        Thread B
                        (acquires lock)
                        balance = 50
                        50 >= 100 ✗
                        ROLLBACK → 422 Insufficient Funds
```

**Layer 1 — `SELECT … FOR UPDATE`** (pessimistic lock)
- Serialises all writes to the same wallet row
- Lock held for microseconds — negligible throughput impact
- Works across multiple application instances (lock is in the DB, not JVM)

**Layer 2 — `@Version`** (optimistic lock)
- Hibernate adds `AND version = ?` to every `UPDATE wallets SET …`
- If two transactions somehow both pass the pessimistic lock, the second commit fails with `ObjectOptimisticLockingFailureException`
- Client receives HTTP 409 and should retry

**Layer 3 — Idempotency key**
- Caller supplies `referenceId` for exactly-once semantics
- Unique partial index `(wallet_id, reference_id) WHERE reference_id IS NOT NULL` enforces this at the DB level

### Why Not `SERIALIZABLE` Isolation?

`SERIALIZABLE` would prevent all anomalies but adds significant overhead (predicate locking, more aborts). Since we explicitly lock the wallet row with `FOR UPDATE`, we already have the serialisation guarantee we need for balance operations. `READ_COMMITTED` + `FOR UPDATE` is the standard pattern for financial applications on PostgreSQL.

### HikariCP Connection Pool

```yaml
hikari:
  maximum-pool-size: 10   # max concurrent DB connections
  minimum-idle: 2          # keep 2 connections warm
  connection-timeout: 30000 # fail fast if no connection available in 30s
```

At 1000 RPS with an average transaction time of 5ms, you need approximately `1000 × 0.005 = 5` concurrent connections. A pool of 10 provides comfortable headroom. Increasing beyond ~20 on a single PostgreSQL instance typically degrades performance due to lock contention at the DB level.

---

## Transaction Management

```java
// Class-level default: all public methods are read-only transactions
@Transactional(readOnly = true)
public class WalletServiceImpl {

    // Write methods override with a full read-write transaction
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse deposit(...) { ... }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse withdraw(...) { ... }

    // Read methods inherit the class-level readOnly = true
    public BalanceResponse getBalance(...) { ... }
}
```

**`readOnly = true` benefits:**
- Hibernate skips dirty checking (no need to track entity changes)
- Some JDBC drivers route read-only transactions to read replicas
- PostgreSQL can skip WAL (Write-Ahead Log) overhead for read-only transactions

**Atomicity guarantee:**
Both `walletRepository.save(wallet)` and `transactionRepository.save(tx)` execute within the same transaction. If the transaction insert fails, the balance update is rolled back — the ledger and the balance are always consistent.

---

## Database Schema

```sql
-- wallets: one row per wallet, balance is the current state
CREATE TABLE wallets (
    id         UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id   UUID         NOT NULL UNIQUE,
    balance    NUMERIC(19,4) NOT NULL DEFAULT 0 CHECK (balance >= 0),
    currency   CHAR(3)      NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    status     VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE'
                            CHECK (status IN ('ACTIVE','SUSPENDED','CLOSED')),
    version    BIGINT       NOT NULL DEFAULT 0,   -- optimistic lock counter
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- transactions: append-only ledger, never updated or deleted
CREATE TABLE transactions (
    id           UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    wallet_id    UUID          NOT NULL REFERENCES wallets(id) ON DELETE CASCADE,
    type         VARCHAR(10)   NOT NULL CHECK (type IN ('DEPOSIT','WITHDRAW')),
    amount       NUMERIC(19,4) NOT NULL CHECK (amount > 0),
    balance_after NUMERIC(19,4) NOT NULL CHECK (balance_after >= 0),
    description  VARCHAR(255),
    reference_id VARCHAR(100),
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- Idempotency: unique per wallet, only when reference_id is provided
CREATE UNIQUE INDEX uq_transactions_wallet_reference
    ON transactions (wallet_id, reference_id)
    WHERE reference_id IS NOT NULL;
```

**Key design decisions:**
- `balance_after` on each transaction — enables point-in-time balance reconstruction without summing all transactions
- `CHECK (balance >= 0)` — database-level guard against negative balances (defence in depth)
- `TIMESTAMPTZ` — timezone-aware timestamps; all stored in UTC
- `NUMERIC(19,4)` — exact decimal arithmetic; never use `FLOAT` for money

---

## Error Handling Pipeline

```
HTTP Request
     │
     ▼
@Valid (Jakarta Bean Validation)
     │
     ├── FAIL → MethodArgumentNotValidException
     │              → GlobalExceptionHandler → 400 Bad Request
     │                 { "errors": { "field": "message" } }
     │
     ▼
Controller calls Service
     │
     ├── ResourceNotFoundException    → 404 Not Found
     ├── WalletAlreadyExistsException → 409 Conflict
     ├── DuplicateTransactionException→ 409 Conflict
     ├── WalletNotActiveException     → 422 Unprocessable Entity
     ├── InsufficientFundsException   → 422 Unprocessable Entity
     ├── IllegalArgumentException     → 400 Bad Request
     ├── ObjectOptimisticLockingFailureException → 409 Conflict (retry)
     └── Exception (catch-all)        → 500 Internal Server Error

All errors return:
{
  "status":    <HTTP status code>,
  "message":   "<human-readable description>",
  "errors":    { "<field>": "<message>" },  // only for 400 validation errors
  "timestamp": "<ISO-8601 UTC timestamp>"
}
```
