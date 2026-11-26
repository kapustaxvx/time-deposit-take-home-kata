# XA Bank Time Deposits — solution

A Java 17 / Spring Boot 3 implementation of the time deposit take-home kata. The original assignment is
in [ASSIGNMENT.md](ASSIGNMENT.md).

- The solution lives in [`java/`](java). The `c#/`, `kotlin/`, `python/` and `typescript/` folders are the
  original starters and are untouched.
- Exactly two endpoints: list time deposits, and apply this month's interest to all of them.
- `TimeDeposit` and `TimeDepositCalculator.updateBalance` keep their API and exact numeric results. Interest rules
  are separate policy classes, so a new plan is a new class.
- Hexagonal layers enforced by ArchUnit, PostgreSQL with Flyway, an OpenAPI contract the API code is generated
  from, Testcontainers tests, and measurements on 1M deposits.

Contents: [Quick start](#quick-start) · [Calling the API](#calling-the-api-from-swagger-ui) ·
[Tests](#running-the-tests) · [Architecture](#architecture) · [Adding a plan](#adding-a-new-plan) ·
[Balance update](#how-the-balance-update-works) · [Scalability](#scalability-measured) ·
[Assumptions](#assumptions) · [Limitations](#known-limitations-and-next-steps) ·
[AI-assisted development](#ai-assisted-development)

## Quick start

Prerequisites: JDK 17 or newer, Docker. Maven is not needed (the wrapper is included).

```bash
git clone <your fork URL> && cd time-deposit-take-home-kata/java
docker compose up -d --wait                                # PostgreSQL 17 on localhost:5432
./mvnw spring-boot:run -Dspring-boot.run.profiles=local    # http://localhost:8080
```

The `local` profile adds demo data: 8 deposits on the plan boundaries (30/31, 45/46 and 365/366 days, and an
unknown plan type) with 3 withdrawals. Without it the schema starts empty.

Stop with `Ctrl+C` and `docker compose down`. The database has no volume, so `down` also resets the data.
A database that was started with the `local` profile will not start without it (Flyway reports the demo-data
migration as "applied but not resolved"). Run `docker compose down` before switching profiles.

## Calling the API from Swagger UI

Open **http://localhost:8080/swagger-ui/index.html**. It shows the hand-written contract
[`openapi.yaml`](java/src/main/resources/static/openapi.yaml) (also served at `/openapi.yaml`).

**List deposits — `GET /time-deposits`**
1. Expand *GET /time-deposits*, click **Try it out**, leave both parameters empty, click **Execute**.
2. You get the first page (100 deposits by default; the demo data has 8), ordered by id, each with its
   withdrawals.
3. To page: set `limit` (1–1000) and pass the `id` of the last deposit you received as `afterId`. A page shorter
   than `limit` is the last one. A `limit` outside 1–1000 returns `400`.

<details>
<summary>Response with the demo data (before any update)</summary>

```json
[
  { "id": 1, "planType": "basic",   "balance": 1000.00,    "days": 30,  "withdrawals": [] },
  { "id": 2, "planType": "basic",   "balance": 1000.00,    "days": 31,
    "withdrawals": [ { "id": 1, "amount": 100.00, "date": "2026-01-15" } ] },
  { "id": 3, "planType": "student", "balance": 1000.00,    "days": 365, "withdrawals": [] },
  { "id": 4, "planType": "student", "balance": 1000.00,    "days": 366, "withdrawals": [] },
  { "id": 5, "planType": "premium", "balance": 1000.00,    "days": 45,  "withdrawals": [] },
  { "id": 6, "planType": "premium", "balance": 1000.00,    "days": 46,
    "withdrawals": [ { "id": 2, "amount": 50.00, "date": "2026-02-01" },
                     { "id": 3, "amount": 25.50, "date": "2026-03-10" } ] },
  { "id": 7, "planType": "basic",   "balance": 1234567.00, "days": 45,  "withdrawals": [] },
  { "id": 8, "planType": "gold",    "balance": 500.00,     "days": 100, "withdrawals": [] }
]
```
`?afterId=6&limit=1` returns `[{"id":7,"planType":"basic","balance":1234567.00,"days":45,"withdrawals":[]}]`.
</details>

**Update all balances — `POST /time-deposits/balance-updates`**
1. Expand it, **Try it out**, **Execute** (no body). The answer is `204 No Content`.
2. Call *GET* again. Each deposit has one month of interest:

| id | plan | days | before | after | why |
|---:|---|---:|---:|---:|---|
| 1 | basic | 30 | 1000.00 | 1000.00 | first 30 days earn nothing |
| 2 | basic | 31 | 1000.00 | **1000.83** | 1% a year, one month: 0.8333 → 0.83 |
| 3 | student | 365 | 1000.00 | **1002.50** | 3% a year |
| 4 | student | 366 | 1000.00 | 1000.00 | no interest after one year |
| 5 | premium | 45 | 1000.00 | 1000.00 | premium starts after 45 days |
| 6 | premium | 46 | 1000.00 | **1004.17** | 5% a year: 4.1666 → 4.17 |
| 7 | basic | 45 | 1234567.00 | **1235595.81** | 1028.8058 → 1028.81 |
| 8 | gold | 100 | 500.00 | 500.00 | unknown plan type earns nothing |

3. Execute the POST again: still `204`, balances do not change. Interest is applied at most once per calendar
   month (UTC). See [How the balance update works](#how-the-balance-update-works).

A `limit` out of range is rejected as a problem detail:
```
HTTP/1.1 400   Content-Type: application/problem+json
{"type":"about:blank","title":"Bad Request","status":400,"detail":"limit must be between 1 and 1000, was 0","instance":"/time-deposits"}
```

The same calls without the UI:
```bash
curl http://localhost:8080/time-deposits
curl "http://localhost:8080/time-deposits?afterId=6&limit=1"
curl -i -X POST http://localhost:8080/time-deposits/balance-updates
```

## Running the tests

```bash
cd java && ./mvnw test      # Docker must be running: integration tests use Testcontainers (PostgreSQL 17)
```

104 tests in five groups:
- **Calculator.** Characterization tests of `updateBalance` (plan boundaries, the binary rounding of `double`),
  plus extensibility tests.
- **Application services on in-memory fakes.** The chunk loop, the UTC month, paging rules.
- **PostgreSQL integration.**
  - SQL and number of queries per page or chunk (no N+1).
  - Rollback of a failed chunk, resume, concurrent calls, a concurrent balance change that must not be lost.
  - Log lines of a run, a completed month and a failed chunk.
  - Schema.
- **Full HTTP tests.** Exact JSON, paging, `400`, update per plan, exactly two endpoints.
- **Contract and architecture.** The contract (two operations, parameter rules) and the ArchUnit layer rules.

Optional coverage report (`target/site/jacoco/index.html`; hand-written production code is at 46/46 branches):
```bash
./mvnw org.jacoco:jacoco-maven-plugin:0.8.16:prepare-agent test org.jacoco:jacoco-maven-plugin:0.8.16:report
```

## Architecture

Hexagonal layers, enforced by [`ArchitectureTest`](java/src/test/java/org/ikigaidigital/ArchitectureTest.java).
Dependencies point inward, the domain and application layers have no framework imports, and there are no
package cycles.

| Layer | Package (`org.ikigaidigital…`) | Contents |
|---|---|---|
| Domain | root, `interest` | `TimeDeposit`, `TimeDepositCalculator` (must stay in the root package); `InterestPolicy` and one class per plan |
| Application | `application` | read models, inbound ports (use cases), outbound ports, services |
| REST adapter | `adapter.in.rest` | controller implementing the interface generated from `openapi.yaml`, DTO mapper |
| Persistence adapter | `adapter.out.persistence` | Spring JDBC repositories, transaction runner |
| Composition root | `bootstrap` | Spring Boot application, wiring of the framework-free classes |

```mermaid
flowchart LR
  REST[adapter.in.rest] --> IN[application: use cases]
  IN --> SVC[application.service]
  SVC --> OUT[application: outbound ports]
  SVC --> DOM[domain: calculator + policies]
  JDBC[adapter.out.persistence] -.implements.-> OUT
  BOOT[bootstrap] --> REST & JDBC & SVC
```

Key decisions:
- **Contract first.** The REST interface and DTOs are generated from `openapi.yaml` on every build
  (openapi-generator), so the code cannot drift from the contract. Swagger UI shows that same file.
- **Two read models.** Interest is calculated on `TimeDeposit` (`double`, as the shared class requires). The GET
  response uses its own read model with exact `BigDecimal` amounts from the database. Balances are stored as
  `NUMERIC(19,2)`.
- **Transactions.** The application layer stays framework-free, so the boundary is a `TransactionRunner` port:
  one transaction per chunk, visible in the use case.
- **Spring JDBC, not JPA.** Each operation is two or three explicit statements. No entities or lazy loading are
  needed.

## Adding a new plan

1. Write a class implementing `InterestPolicy` in `org.ikigaidigital.interest`:
   ```java
   public final class LoyaltyInterestPolicy implements InterestPolicy {
       private static final AnnualRate RATE = new AnnualRate(0.07);

       @Override
       public String planType() {
           return "loyalty";
       }

       @Override
       public double monthlyInterest(InterestContext deposit) {
           // Opt in to the common rule only if the new plan has it.
           return InterestFreePeriod.hasEnded(deposit.days()) ? RATE.monthlyInterestOn(deposit.balance()) : 0.0;
       }
   }
   ```
2. Register it in the no-argument constructor of `TimeDepositCalculator`. Existing policies, the calculator logic
   and the database stay unchanged, because `plan_type` has no CHECK constraint.
3. Add its boundary cases to the calculator tests.

A rule that needs a new criterion (for example the customer's age) gets it as a new field of `TimeDeposit`, as the
assignment expects. The field is then added to `InterestContext` and to its one mapping in
`TimeDepositCalculator.toContext`. Existing policies do not read it and stay unchanged.

The README's "no interest for the first 30 days" rule applies to the existing plans, so it is a helper that each
policy uses explicitly, not something the calculator imposes on every plan.

Rates are constants in code. If the business needs to change them without a release, the next step is to load
them from configuration or a table into the same policies.

## How the balance update works

Each call applies one month of interest for the current calendar month (UTC), at most once per month. The
technical table `balance_update_runs` (one row per month) records progress. The two tables from the assignment
keep exactly the specified columns.

1. The run row for the month is created if it is missing (`INSERT ... ON CONFLICT DO NOTHING`).
2. Deposits are processed in id order, `chunk-size` (5000) at a time. Each chunk runs in its own transaction:
   1. lock the month's row (`SELECT ... FOR UPDATE`);
   2. read and lock the next chunk after the stored checkpoint (`SELECT ... FOR UPDATE`);
   3. apply `TimeDepositCalculator.updateBalance`;
   4. write the balances in one statement;
   5. save the new checkpoint.
3. A short chunk is the last one: the row is marked `COMPLETED`.

Consequences:
- **Repeated call** in the same month: nothing to do, `204`.
- **Interrupted run:** only the failed chunk rolls back. The next call resumes after the last committed chunk.
- **Concurrent calls:** they take turns on the row lock chunk by chunk. Every deposit is updated exactly once, and
  both callers get `204`, so there is no `409`.
- **No deadlocks between runs:** locks are always taken in the same order, the run row first and then the
  deposits in id order. Another writer that locks several deposits in a different order can still deadlock with a
  chunk. PostgreSQL then aborts one of the two; if it is the chunk, the call fails and the next one resumes.

**Logging.** Each call logs one line at INFO when the run starts or continues (with the deposit id it continues
after), one when it completes (deposits processed by this call, duration) or that the month is already done, and a
WARN with the stopping point when a chunk fails. Every chunk is logged at DEBUG
(`logging.level.org.ikigaidigital.application=DEBUG`). Balances are not logged. The service uses the JDK's
`System.Logger`, so the application layer stays free of logging libraries; Spring Boot routes it to Logback.

## Scalability (measured)

Measured on 1M deposits with 2M withdrawals.
- **Setup:** Apple M1 Pro, Docker with 10 CPUs and 4.8 GB, PostgreSQL 17 with default settings, JDK 17.
- **Method:** times are `curl` totals after one warm-up call. They show proportions on one machine, not
  guarantees.

**Balance update, 1M deposits**

| chunk-size | one `UPDATE` per row (JDBC batch) | one `UPDATE ... FROM unnest(...)` per chunk (current) |
|---:|---:|---:|
| 100 | 41–53 s | 24 s |
| 1000 | 20–25 s | 5.7–6.7 s |
| 2000 | 20–22 s | 4.5 s |
| **5000** (current) | 18.4 s | **3.8 s** |
| 10000 | 17–20 s | 3.6–3.8 s |

- **Why `unnest`:** the batch of single-row updates was the bottleneck. A chunk is now written with one statement
  that joins its ids and balances as arrays.
- **Why 5000:** past 5000 the gain is a few percent, and each chunk's transaction stays around 20 ms.
- **Memory is flat:** the largest heap after GC during the update was 21 MB on 100k deposits and 22 MB on 1M. The
  1M update also completes with `-Xmx24m` (5.5 s), far less than the table would need.
- **Locking the chunk costs nothing measurable:** since the chunk is read `FOR UPDATE`, the update was measured
  again, alternating with the build before that change on the same database: 5.2–5.8 s with the lock,
  5.3–6.1 s without (warm, chunk-size 5000). Both are slower than the 3.8 s above on that day, so the table
  compares chunk sizes and write strategies with each other; absolute times vary between runs.

**Listing, 1M deposits**
- A page of 1000 takes 7–30 ms.
- The last page (`afterId=999000`) takes 10–14 ms, about the same as the first. Both queries are index scans
  (primary key, and the withdrawals foreign-key index).
- Reading all 1M deposits takes 1001 requests and about 12 s of request time. It also works with `-Xmx32m`.

**Reproduce**

From `java/`, with an empty database:
```bash
docker compose down && docker compose up -d --wait
./mvnw -q package -DskipTests
java -jar target/time-deposit-kata-1.0-SNAPSHOT.jar &     # default profile: schema only
docker compose exec -T postgres psql -U time_deposit -d time_deposit -v n=1000000 < perf/load-data.sql
perf/measure.sh all                                        # update, then first/deep page and a full walk
```
`measure.sh` deletes this month's run row before timing the update, otherwise a repeat would be a no-op. The
first update after a start is slower, because the JVM has not warmed up yet: about 6 s here instead of 3.8 s.
Run `perf/measure.sh post` again for the warm number.

## Assumptions

| # | Assumption | Where it is stated |
|---|---|---|
| A1 | Stack: Java 17, Spring Boot 3, Maven wrapper, PostgreSQL, Flyway, Testcontainers, OpenAPI; work only in `java/`. | `pom.xml`, `CLAUDE.md` |
| A2 | `TimeDeposit` stays as it was: package, constructor, getters, `setBalance`, `Double` balance. | the class is unchanged; `CLAUDE.md`, `ArchitectureTest` |
| A3 | `updateBalance` keeps its signature and exact results: `double` arithmetic, only the interest rounded HALF_UP to cents (from the exact binary value), unknown plan type earns nothing. | `TimeDepositCalculator`, `AnnualRate`, policies |
| A4 | "Scalable" means a new plan is a new class plus one registration line, a new criterion leaves existing policies unchanged, and both endpoints work on a large table without loading it whole, N+1 queries or one giant transaction. | `InterestPolicy`, `JdbcTimeDepositRepository`, `UpdateAllBalancesService` |
| A5 | One call = one month of interest for the current calendar month (UTC), at most once; overlapping calls must not lose or repeat interest. | `UpdateAllBalancesUseCase`, `UpdateAllBalancesService`, `V2` migration |
| A6 | `days` is not changed by the update: deposits do not age through monthly runs. | `TimeDepositRepository.saveBalances` |
| A7 | snake_case in the database (`time_deposits`, `plan_type`), the README's camelCase in the API. | `V1` migration, `openapi.yaml` |
| A8 | `withdrawals` in the response are `{id, amount, date}`; they do not affect interest. | `openapi.yaml`, `TimeDepositRepository.findChunkAfter` |
| A9 | No input validation or error handling beyond what the API needs: the only explicit error is `400` for an out-of-range `limit`. | `TimeDepositController` |
| A10 | A deposit has few withdrawals: a page bounds the number of deposits, and each one carries all its withdrawals. | `JdbcTimeDepositRepository` |
| — | "Retrieve all time deposits" is served page by page, because an unbounded response does not scale. The items keep the README schema; calling without parameters returns the first page. | `GetTimeDepositsUseCase`, `openapi.yaml` |

## Known limitations and next steps

- **No catch-up:** a month whose run was interrupted and never resumed in that month is not caught up later. Each
  call works on the current month only.
- **Deposits do not age:** `days` never changes (A6). Whoever owns the records must maintain it.
- **Synchronous update:** the request lasts as long as the run, about 4–6 s per 1M deposits here. Running it in the
  background (`202` and polling) would add an endpoint, which the assignment forbids.
- **One run at a time:** chunks are processed one after another; more callers or instances take turns instead of
  adding throughput. The next step for much larger tables is splitting the id range among parallel workers, each
  with its own checkpoint.
- **Inconsistent pages during a run:** pages are read independently, so while an update is running one page may
  already include this month's interest and the next one may not.
- **No authentication:** anyone who can reach the API can trigger the update.
- **Rates in code:** see [Adding a new plan](#adding-a-new-plan) for moving them to configuration or a table.
- **Duplicated page limit:** the maximum `limit` (1000) is written in both the contract and `application.yml`.
  A test checks that they match.
- **PostgreSQL not tuned:** it runs with default settings. `fillfactor` for HOT updates and autovacuum would be
  the next things to look at.

## AI-assisted development

**Tools**
- [Claude Code](https://docs.anthropic.com/en/docs/claude-code) (CLI) with Claude Opus 5.5, for analysis,
  planning, code, tests, SQL, the contract, the measurement scripts and the documentation.
- IntelliJ IDEA for reading and reviewing the code.

**Setup in this repository**
- [`CLAUDE.md`](CLAUDE.md) holds the rules every agent session loads:
  - the hard constraints from the assignment;
  - layering rules and BOM version policy;
  - tests before refactoring, behaviour over call checks, explicit boundaries;
  - comment every assumption;
  - commit format, no AI co-author trailers.
- [`.claude/settings.json`](.claude/settings.json) holds the permissions:
  - allowed: the Maven wrapper, `docker compose`, read-only git;
  - denied: force push and edits to the other language folders.
- [`.claude/commands/`](.claude/commands) holds the four custom slash commands that drove every task. They are
  committed unchanged and written in Russian, the author's working language:
  - `/task-analyze` writes the requirements, current data flow, contracts, blast radius and open questions;
  - `/task-plan` turns that into step-by-step changes with a test matrix, risks and a definition of done;
  - `/task-implement` follows the plan, records deviations and asks before running builds, the application or
    commits;
  - `task-docs.md` defines the three per-task documents and a knowledge index.

  To reuse them, copy them into `~/.claude/commands/`: the commands read `task-docs.md` from that path. They can
  also read tasks from Yandex Tracker; here tasks came from a local plan instead.

**Workflow.** The work was split into a local plan of 19 tasks: characterization tests, policy refactoring,
schema, ports, use cases, run guard, contract, REST, measurements, test review, code review, documentation and
submission. That plan is not committed. Each task went through three steps:
1. **Analysis.** The agent read the code and the earlier task notes and asked the author only the questions that
   changed behaviour or the contract. Examples:
   - paginate instead of returning everything;
   - no `409` for a repeated update;
   - `POST /time-deposits/balance-updates`;
   - which redundant tests to delete.
2. **Plan.** The agent re-checked the analysis against the code and corrected it when it was wrong.
3. **Implementation.** The agent wrote tests first, ran them only with the author's permission, and broke the code
   deliberately (mutations) to prove each new test can fail. It committed only on the author's "yes", one task
   or one logical step per commit.

The per-task notes (decisions, rejected alternatives, pitfalls) stayed local next to the plan. Commit
messages start with the task id (`TEST-n: ...`); a task with only analysis (TEST-3) has no commit.

**What the AI did and what the author did.**
- **AI:** it wrote practically all code, tests and documents, and ran the builds, tests, mutations, local runs
  and 1M-row measurements.
- **Author:**
  - made every decision with a real trade-off (pagination limits, the run guard design, the error format,
    replacing the batch update, which tests to remove);
  - approved each run and commit;
  - reviewed the diffs.

The AI was used for all of it because the task asked for it explicitly, and because a written plan with a
check at every step kept that safe.

**How the output was checked**
- Characterization tests pinned the calculator before refactoring.
- Every behavioural test was confirmed with a mutation that had to make it fail.
- ArchUnit guards the layers, and a contract test guards the API.
- Performance claims were measured, not assumed.
- Every command in this README was run on a fresh container before committing.

The checks also caught the AI's own mistakes:
- a wrong springdoc property that would have switched off Swagger UI (`api-docs.enabled` instead of
  `enable-default-api-docs`);
- a test helper that hung under a mutation;
- an integer overflow in the data generator;
- a result that a JSON formatter silently changed (`1000.00` → `1000.0`).
