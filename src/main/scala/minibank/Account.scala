package minibank

import java.util.UUID

/** An account and its balance at a given moment. */
final case class Account(id: UUID, holder: String, balance: BigDecimal)
