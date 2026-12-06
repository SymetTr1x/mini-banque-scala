package minibanque

import java.time.Instant
import java.util.UUID

enum TypeTransaction:
  case Depot, Retrait, Virement

/** Un dépôt renseigne la destination, un retrait la source et un virement les deux. */
final case class Transaction(
    id: UUID,
    typeTransaction: TypeTransaction,
    montant: BigDecimal,
    compteSource: Option[UUID],
    compteDest: Option[UUID],
    date: Instant
)
