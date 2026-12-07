package minibanque

import java.time.Instant
import java.util.UUID

enum TypeTransaction:
  case Depot, Retrait, Virement

/** Deposits have a destination, withdrawals have a source, and transfers have both. */
final case class Transaction(
    id: UUID,
    typeTransaction: TypeTransaction,
    montant: BigDecimal,
    compteSource: Option[UUID],
    compteDest: Option[UUID],
    date: Instant
)
