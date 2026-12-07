package minibank

import java.time.Instant
import java.util.UUID

enum TransactionType:
  case Deposit, Withdrawal, Transfer

/** Deposits have a destination, withdrawals have a source, and transfers have both. */
final case class Transaction(
    id: UUID,
    transactionType: TransactionType,
    amount: BigDecimal,
    sourceAccountId: Option[UUID],
    destinationAccountId: Option[UUID],
    timestamp: Instant
)
