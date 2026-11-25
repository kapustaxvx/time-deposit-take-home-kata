# Time Deposit Kata — rules for AI agents

Project rules for any AI coding agent working in this repository. The business requirements are in `README.md`; this file says how to work.

## Scope
- The solution lives in `java/` only. Do not touch `c#/`, `kotlin/`, `python/`, `typescript/`.
- Build and test with the Maven wrapper from `java/`: `./mvnw test` (unit and integration), `./mvnw verify` (full build). Java 17.

## Hard constraints (from README — never break)
- `org.ikigaidigital.TimeDeposit` is a shared class: keep its package, constructor, getters, `setBalance` and the `Double` balance type.
- `TimeDepositCalculator.updateBalance(List<TimeDeposit>)` keeps its package, signature and exact numeric results: `double` arithmetic, interest rounded HALF_UP to 2 decimals, balance itself not rounded, unknown plan type → no interest.
- Exactly two HTTP endpoints: update all balances, get all time deposits. Never add another one (no health/debug/admin endpoints).
- Tables `time_deposits` and `withdrawals` have exactly the columns from README.

## Architecture
- Hexagonal: `domain` (no Spring, no persistence) ← `application` (use cases + ports) ← `adapter.in.rest` / `adapter.out.persistence`.
- Dependencies point inward only. Domain and application never import framework or infrastructure classes (enforced by an ArchUnit test).
- New interest rules are added as a new policy class, without editing the calculator or other policies.
- Scalability: never load the whole `time_deposits` table into memory; no N+1 queries; process updates in bounded chunks.
- No abstraction without a concrete reason in this codebase. Do not over-engineer.

## Working process
- Write or extend tests before refactoring; run the relevant tests after every small step and the full suite at the end of each task.
- Tests check behaviour and results, not method calls. Use mocks only at real boundaries; prefer in-memory fakes and Testcontainers (PostgreSQL).
- Test boundaries explicitly (e.g. 30/31 days, 45/46, 365/366).
- State every assumption the code relies on in a short comment next to that code.
- Remove dead code, unused dependencies and unused config in the same change that makes them unused.

## Commits
- Atomic: one logical change per commit, build green at every commit.
- Message format: `TEST-<n>: <imperative summary>` in English, with an optional body explaining why.
- No AI co-author trailers. Never commit secrets, `.claude/settings.local.json`, or IDE files.
