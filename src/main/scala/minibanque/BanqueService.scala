package minibanque

import java.util.UUID
import zio.{IO, UIO}

/** Domain errors that the HTTP layer can map to client responses. */
enum ErreurBanque:
  case CompteIntrouvable(id: UUID)
  case SoldeInsuffisant(id: UUID, solde: BigDecimal, montant: BigDecimal)
  case MontantInvalide(montant: BigDecimal)
  case TitulaireInvalide
  case VirementMemeCompte(id: UUID)
  case SoldeNonNul(id: UUID, solde: BigDecimal)

/** Shared contract for the bank service and the HTTP API. */
trait BanqueService:
  def creer(titulaire: String): IO[ErreurBanque, Compte]
  def modifier(id: UUID, titulaire: String): IO[ErreurBanque, Compte]
  def supprimer(id: UUID): IO[ErreurBanque, Unit]

  /** Lists accounts sorted by holder, with UUIDs breaking ties. */
  def lister: UIO[List[Compte]]
  def deposer(id: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction]
  def retirer(id: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction]
  def virer(source: UUID, destination: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction]

  /** Lists successful operations in commit order.
    * Concurrent operations may have timestamps in a different order.
    */
  def historique: UIO[Vector[Transaction]]
