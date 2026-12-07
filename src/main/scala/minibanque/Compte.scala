package minibanque

import java.util.UUID

/** An account and its balance at a given moment. */
final case class Compte(id: UUID, titulaire: String, solde: BigDecimal)
