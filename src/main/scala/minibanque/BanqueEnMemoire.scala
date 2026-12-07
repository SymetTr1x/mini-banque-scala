package minibanque

import java.util.UUID
import zio.{Clock, IO, Random, Ref, UIO, ZIO}

import ErreurBanque.*

object BanqueEnMemoire:
  private final case class Etat(compteParId: Map[UUID, Compte], historique: Vector[Transaction]):
    def compte(id: UUID): Either[ErreurBanque, Compte] =
      compteParId.get(id).toRight(CompteIntrouvable(id))

    def avecCompte(compte: Compte): Etat =
      copy(compteParId = compteParId.updated(compte.id, compte))

    def avecTransaction(transaction: Transaction): Etat =
      copy(historique = historique :+ transaction)

  /** Chaque instance démarre avec un état vide et indépendant. */
  def creer: UIO[BanqueService] =
    Ref.make(Etat(Map.empty, Vector.empty)).map(ref => new BanqueEnMemoire(ref))

final class BanqueEnMemoire private (ref: Ref[BanqueEnMemoire.Etat]) extends BanqueService:
  import BanqueEnMemoire.Etat

  override def creer(titulaire: String): IO[ErreurBanque, Compte] =
    ZIO.fromEither(validerTitulaire(titulaire)).flatMap(ajouterCompte)

  private def ajouterCompte(titulaire: String): UIO[Compte] =
    for
      id <- Random.nextUUID
      compte = Compte(id, titulaire, BigDecimal(0))
      ajoute <- ref.modify { etat =>
        // Une collision d'UUID déclenche un nouvel essai et préserve le compte existant.
        if etat.compteParId.contains(id) then (false, etat)
        else (true, etat.avecCompte(compte))
      }
      resultat <- if ajoute then ZIO.succeed(compte) else ajouterCompte(titulaire)
    yield resultat

  override def modifier(id: UUID, titulaire: String): IO[ErreurBanque, Compte] =
    actualiser { etat =>
      for
        compte <- etat.compte(id)
        nom <- validerTitulaire(titulaire)
      yield
        val modifie = compte.copy(titulaire = nom)
        (modifie, etat.avecCompte(modifie))
    }

  override def supprimer(id: UUID): IO[ErreurBanque, Unit] =
    actualiser { etat =>
      etat.compte(id).flatMap { compte =>
        if compte.solde == BigDecimal(0) then Right(((), etat.copy(compteParId = etat.compteParId - id)))
        else Left(SoldeNonNul(id, compte.solde))
      }
    }

  override def lister: UIO[List[Compte]] =
    ref.get.map(_.compteParId.values.toList.sortBy(compte => (compte.titulaire, compte.id.toString)))

  override def historique: UIO[Vector[Transaction]] =
    ref.get.map(_.historique)

  override def deposer(id: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction] =
    for
      transaction <- preparerTransaction(TypeTransaction.Depot, montant, None, Some(id))
      resultat <- actualiser { etat =>
        etat.compte(id).map { compte =>
          val credite = crediter(compte, montant)
          (transaction, etat.avecCompte(credite).avecTransaction(transaction))
        }
      }
    yield resultat

  override def retirer(id: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction] =
    for
      transaction <- preparerTransaction(TypeTransaction.Retrait, montant, Some(id), None)
      resultat <- actualiser { etat =>
        for
          compte <- etat.compte(id)
          debite <- debiter(compte, montant)
        yield (transaction, etat.avecCompte(debite).avecTransaction(transaction))
      }
    yield resultat

  override def virer(source: UUID, destination: UUID, montant: BigDecimal): IO[ErreurBanque, Transaction] =
    for
      _ <- ZIO.fail(VirementMemeCompte(source)).when(source == destination)
      transaction <- preparerTransaction(TypeTransaction.Virement, montant, Some(source), Some(destination))
      resultat <- actualiser { etat =>
        for
          compteSource <- etat.compte(source)
          compteDestination <- etat.compte(destination)
          debite <- debiter(compteSource, montant)
        yield
          val credite = crediter(compteDestination, montant)
          val nouvelEtat = etat.avecCompte(debite).avecCompte(credite).avecTransaction(transaction)
          (transaction, nouvelEtat)
      }
    yield resultat

  private def validerTitulaire(titulaire: String): Either[ErreurBanque, String] =
    val nom = titulaire.strip()
    Either.cond(nom.nonEmpty, nom, TitulaireInvalide)

  // Les opérations java.math.BigDecimal sans MathContext conservent tous les chiffres.
  private def crediter(compte: Compte, montant: BigDecimal): Compte =
    compte.copy(solde = BigDecimal(compte.solde.bigDecimal.add(montant.bigDecimal)))

  private def debiter(compte: Compte, montant: BigDecimal): Either[ErreurBanque, Compte] =
    if compte.solde < montant then Left(SoldeInsuffisant(compte.id, compte.solde, montant))
    else Right(compte.copy(solde = BigDecimal(compte.solde.bigDecimal.subtract(montant.bigDecimal))))

  private def preparerTransaction(
      typeTransaction: TypeTransaction,
      montant: BigDecimal,
      source: Option[UUID],
      destination: Option[UUID]
  ): IO[ErreurBanque, Transaction] =
    for
      _ <- ZIO.fail(MontantInvalide(montant)).when(montant <= 0 || montant.bigDecimal.stripTrailingZeros().scale() > 2)
      id <- Random.nextUUID
      // L'horodatage précède la mise à jour. Sous concurrence, seul l'ordre d'insertion fait foi.
      date <- Clock.instant
    yield Transaction(id, typeTransaction, montant, source, destination, date)

  // Ref.modify applique une transition pure. En cas d'échec, il conserve l'état courant.
  private def actualiser[A](transition: Etat => Either[ErreurBanque, (A, Etat)]): IO[ErreurBanque, A] =
    ref.modify { etat =>
      transition(etat) match
        case Right((resultat, nouvelEtat)) => (Right(resultat), nouvelEtat)
        case Left(erreur) => (Left(erreur), etat)
    }.absolve
