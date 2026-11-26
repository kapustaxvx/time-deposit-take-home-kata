# Time Deposit Refactoring Kata - Take-Home Assignment

## XA Bank Time Deposit

### Context
A junior developer implemented domain logic for a time deposit system but did not complete the API functionality. Your task is to refactor the existing codebase to implement all required functionalities based on the provided business requirements, ensuring no breaking changes occur.

### Requirements

1. **API Endpoints**:
    - Create a RESTful API endpoint to update the balances of all time deposits in the database.
    - Create a RESTful API endpoint to retrieve all time deposits.
        - The GET endpoint should return a list of all time deposits with the following schema:
            - `id`
            - `planType`
            - `balance`
            - `days`
            - `withdrawals`

2. **Database Setup**:
    - Store all time deposit plans in a database.
    - Define the following tables:
        - `timeDeposits`:
            - `id`: Integer (primary key)
            - `planType`: String (required)
            - `days`: Integer (required)
            - `balance`: Decimal (required)
        - `withdrawals`:
            - `id`: Integer (primary key)
            - `timeDepositId`: Integer (foreign key, required)
            - `amount`: Decimal (required)
            - `date`: Date (required)

3. **Interest Calculation**:
    - Implement logic to calculate monthly interest based on the plan type:
        - **Basic Plan**: 1% interest
        - **Student Plan**: 3% interest (no interest after 1 year)
        - **Premium Plan**: 5% interest (interest starts after 45 days)
    - No interest is applied for the first 30 days for any existing plans.

4. **Refactoring Constraints**:
    - Do not introduce breaking changes to the shared `TimeDeposit` class or modify the `updateBalance` method signature.
    - Ensure the design is extensible to accommodate future complexities in interest calculations.

5. **Code Quality**:
    - Adhere to SOLID principles, design patterns, and clean code practices where applicable.

6. **AI-Assisted Development**:
    - Set up an AI harness or agent workflow and use it throughout the development for this take-home exercise.
    - Briefly document the tools and setup used (e.g., LLMs, coding assistants, agentic frameworks, configuration).
    - Ensure your AI setup is practical and reproducible.
    - Include any custom rules, system prompts, or agent configurations used.
    - Include a brief summary of which parts of the solution were AI-assisted and why.

### Important Guidelines
- The existing `TimeDepositCalculator.updateBalance` method is functioning correctly. Ensure its behavior remains unchanged after refactoring.
- The final solution must include **exactly two API endpoints**. Do not develop additional endpoints.
- **Do not** create a pull request or a new branch in the ikigai-digital repository. Instead, fork the repository into your own GitHub repository and develop the solution there.
- Handling invalid input or exceptions is not required.
- Use any tools, frameworks, or libraries you find suitable.
- In case of ambiguity, make logical assumptions and justify them in code comments.

### Preferred Stack
- Use an OpenAPI Swagger contract.
- Embrace Hexagonal Architecture.
- Follow atomic commit practices.
- Utilize testcontainers.
- Leverage AI-assisted development tools for code generation, testing, and refactoring.

### Submission Instructions
- Provide clear instructions on how to trigger the endpoints using the Swagger contract.
- Email the link to your public GitHub repository.
---

## Scalability (measured)

Both endpoints were measured on 1M time deposits with 2M withdrawals. Neither loads the whole table:
the balance update reads and writes keyset chunks of `time-deposit.balance-update.chunk-size` deposits,
each in its own transaction, and `GET /time-deposits` reads one page (at most 1000 deposits) with two queries.

**Setup:** Apple M1 Pro (10 cores, 16 GB), Docker with 10 CPUs and 4.8 GB, PostgreSQL 17 with default
settings (`docker-compose.yml`), JDK 17. Dataset from `java/perf/load-data.sql`: 1M deposits (basic,
student, premium and 1% of an unknown plan, `days` across the 30/45/365 boundaries), 0–4 withdrawals each,
245 MB on disk. Times are `curl` totals after one warm-up call; numbers are from one machine and show
proportions rather than guarantees.

### Balance update, 1M deposits

| chunk-size | one `UPDATE` per row (JDBC batch) | one `UPDATE ... FROM unnest(...)` per chunk |
|---:|---:|---:|
| 100 | 41–53 s | 24 s |
| 500 | 23 s | 7.7–9.2 s |
| 1000 | 20–25 s | 5.7–6.7 s |
| 2000 | 20–22 s | 4.5 s |
| **5000** | 18.4 s | **3.7–3.8 s** (median of 3: 3.8 s) |
| 10000 | 17–20 s | 3.6–3.8 s |

The batch of single-row updates was the bottleneck, so a chunk is now written with one statement that joins
the ids and balances as arrays. `chunk-size` is set to **5000**: past it the gain is a few percent, while
each chunk's transaction (and its row locks) stays around 20 ms.

**Memory stays flat.** The largest heap after GC while the update ran was 21 MB on 100k deposits and 22 MB
on 1M (`-Xmx512m`, GC log). The update of 1M deposits also completes with `-Xmx24m` (5.5 s) — far less than
the table itself would need; with 16 MB the application does not start at all.

### Listing, 1M deposits

| Request | Time |
|---|---:|
| first page, default `limit` (100) | 6 ms |
| first page, `limit=1000` | 7–30 ms |
| last page, `afterId=999000&limit=1000` | 10–14 ms |
| all 1M deposits, 1001 pages of 1000 | 11.4–12.0 s of request time (about 12 ms per page) |

A deep page costs the same as the first one: both queries use index scans (primary key, and
`idx_withdrawals_time_deposit_id` for the withdrawals of the page), 1.2 ms and 1.5 ms in PostgreSQL for the last
page. The walk also runs with `-Xmx32m`, heap after GC 22 MB.

### Reproduce

From `java/`, with an empty local database (`docker compose down` first if it was used with the `local` profile):

```bash
docker compose up -d --wait
./mvnw -q package -DskipTests
java -jar target/time-deposit-kata-1.0-SNAPSHOT.jar &   # creates the schema; default profile, no demo data
docker compose exec -T postgres psql -U time_deposit -d time_deposit -v n=1000000 < perf/load-data.sql
perf/measure.sh all                                       # update, then first/deep page and a full walk
```

`perf/measure.sh post` deletes this month's row from `balance_update_runs` before timing, because a second
update in the same month is a no-op by design. Known limits: the update is a synchronous request (about 4 s
for 1M here, proportionally longer for more), and PostgreSQL itself was not tuned.
