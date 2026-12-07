package minibanque

import java.util.UUID
import zio.{IO, UIO}

/** Erreurs métier que la couche HTTP peut traduire en réponses client. */
enum ErreurBanque:
  case CompteIntrouvable(id: UUID)
  case SoldeInsuffisant(id: UUID, solde: BigDecimal, montant: BigDecimal)
  case MontantInvalide(montant: BigDecimal)
  case TitulaireInvalide
  case VirementMemeCompte(id: UUID)
  case SoldeNonNul(id: UUID, solde: BigDecimal)

/** Contrat partagé entre le service bancaire et l'API HTTP. */
trait BanqueService:
  def creer(titulaire: String): IO[ErreurBanque, Compte]
  def modifier(id: UUID, titulaire: String): IO[ErreurBanque, Compte]
  def supprimer(id: UUID): IO[ErreurBanque, Unit]

  /** Trie les comptes par titulaire, puis par UUID en cas d'égalité. */
  def lister: UIO[List[Compte]]
  def deposer(id: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction]
  def retirer(id: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction]
  def virer(source: UUID, destination: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction]

  /** Renvoie les opérations réussies dans l'ordre de leur application.
    * Sous concurrence, leurs dates peuvent apparaître dans un ordre différent.
    */
  def historique: UIO[Vector[Transaction]]
