package minibanque

import java.util.UUID

/** Un compte et son solde à un instant donné. */
final case class Compte(id: UUID, titulaire: String, solde: BigDecimal)
