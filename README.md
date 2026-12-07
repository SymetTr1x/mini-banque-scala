# Scala Mini Bank

A functional programming project at Polytech. The goal is to build an in-memory banking REST API for managing accounts, depositing, withdrawing and transferring money, exporting transaction history to CSV, and ranking accounts by balance.

## Installation

Install Java 21 and sbt. The project uses the same Scala and ZIO versions as the course exercises.

```sh
git clone https://github.com/SymetTr1x/mini-banque-scala.git
cd mini-banque-scala
sbt test
```

The Scala sources live in `src/main/scala/minibank` and the tests in `src/test/scala/minibank`.

## Bank service

Create one service instance at startup with `minibank.InMemoryBank.make` and share it across the HTTP routes. Route tests can inject a stub that implements `minibank.BankService`.

- An account starts with a zero balance. After trimming whitespace, the holder must be nonempty. Only the holder can be updated. Deletion requires a zero balance.
- `listAccounts` sorts accounts by holder and uses the UUID to break ties.
- Deposits, withdrawals and transfers require positive amounts representable in whole cents. For example, `1.230` is accepted and `0.001` returns `InvalidAmount`. Amounts use `BigDecimal` with no business limit. A transfer requires two distinct accounts and sufficient funds in the source account.
- `deposit`, `withdraw` and `transfer` return the recorded transaction. `history` returns successful operations in commit order, including operations on deleted accounts. Each UTC timestamp is captured during preparation, so timestamps can be out of order under concurrency. Exports should preserve the order returned by `history`.
- `AccountNotFound` maps to HTTP 404. `InvalidAmount`, `InvalidHolder` and `SameAccountTransfer` map to HTTP 400. `InsufficientFunds` and `NonZeroBalance` map to HTTP 409.

## Concurrency

Accounts and history share a single ZIO `Ref`. One `Ref.modify` checks the current balance, debits the source account, credits the destination and appends the transaction. A rejected operation preserves the current state. Restarting clears the in-memory data.

The concurrency test runs 1,000 one-unit transfers from an account that starts with 600. It checks for 600 successes and 400 rejections, verifies that the total balance is preserved and confirms that every successful transfer appears in the history.

## Project parts

- **A — Bank service.** In-memory state with ZIO, atomic operations and concurrency tests.
- **B — REST API.** Tapir routes, JSON, HTTP status codes, the server entry point and Swagger.
- **C — Pure functions and documentation.** CSV export, account ranking, unit tests, the build and usage examples.

The HTTP entry point for `sbt run` is provided by part B.
