package minibanque

import java.util.UUID
import zio.{Clock, ZIO}
import zio.test.{TestRandom, ZIOSpecDefault, assertTrue, suite, test}

import ErreurBanque.*

object BanqueEnMemoireSpec extends ZIOSpecDefault:
  private val montant = BigDecimal("10.50")
  private val inconnu = new UUID(0, 0)

  def spec = suite("BanqueEnMemoire")(
    test("crée, renomme puis supprime un compte vide") {
      for
        banque <- BanqueEnMemoire.creer
        compte <- banque.creer("  Ada  ")
        modifie <- banque.modifier(compte.id, "Grace")
        comptes <- banque.lister
        _ <- banque.supprimer(compte.id)
        apres <- banque.lister
        historique <- banque.historique
      yield assertTrue(
        compte.titulaire == "Ada",
        compte.solde == BigDecimal(0),
        modifie == compte.copy(titulaire = "Grace"),
        comptes == List(modifie),
        apres.isEmpty,
        historique.isEmpty
      )
    },
    test("retries an account ID collision without overwriting the existing account") {
      val firstId = new UUID(0, 1)
      val nextId = new UUID(0, 2)

      for
        _ <- TestRandom.feedUUIDs(firstId, firstId, nextId)
        bank <- BanqueEnMemoire.creer
        first <- bank.creer("Ada")
        second <- bank.creer("Grace")
        accounts <- bank.lister
      yield assertTrue(first.id == firstId, second.id == nextId, accounts == List(first, second))
    },
    test("refuse les titulaires vides") {
      for
        banque <- BanqueEnMemoire.creer
        creation <- banque.creer("  ").either
        compte <- banque.creer("Ada")
        modification <- banque.modifier(compte.id, "\t").either
        comptes <- banque.lister
      yield assertTrue(
        creation == Left(TitulaireInvalide),
        modification == Left(TitulaireInvalide),
        comptes == List(compte)
      )
    },
    test("liste les comptes dans l'ordre des titulaires, puis des UUID") {
      for
        banque <- BanqueEnMemoire.creer
        grace <- banque.creer("Grace")
        premiereAda <- banque.creer("Ada")
        secondeAda <- banque.creer("Ada")
        comptes <- banque.lister
      yield
        val adas = List(premiereAda, secondeAda).sortBy(_.id.toString)
        assertTrue(comptes == adas :+ grace)
    },
    test("enregistre les dépôts, les retraits et les virements dans l'ordre d'application") {
      for
        banque <- BanqueEnMemoire.creer
        source <- banque.creer("Ada")
        destination <- banque.creer("Grace")
        date <- Clock.instant
        depot <- banque.deposer(source.id, montant)
        retrait <- banque.retirer(source.id, BigDecimal("1.25"))
        virement <- banque.virer(source.id, destination.id, BigDecimal("9.25"))
        comptes <- banque.lister
        historique <- banque.historique
      yield assertTrue(
        comptes.toSet == Set(source, destination.copy(solde = BigDecimal("9.25"))),
        historique == Vector(depot, retrait, virement),
        historique.map(_.id).distinct.size == 3,
        historique.forall(_.date == date),
        depot.typeTransaction == TypeTransaction.Depot,
        depot.compteSource.isEmpty,
        depot.compteDest.contains(source.id),
        retrait.typeTransaction == TypeTransaction.Retrait,
        retrait.compteSource.contains(source.id),
        retrait.compteDest.isEmpty,
        virement.typeTransaction == TypeTransaction.Virement,
        virement.montant == BigDecimal("9.25"),
        virement.compteSource.contains(source.id),
        virement.compteDest.contains(destination.id)
      )
    },
    test("refuse les opérations invalides sans modifier les comptes ni l'historique") {
      for
        banque <- BanqueEnMemoire.creer
        source <- banque.creer("Ada")
        destination <- banque.creer("Grace")
        depot <- banque.deposer(source.id, montant)
        depotNegatif <- banque.deposer(source.id, BigDecimal(-1)).either
        retraitNul <- banque.retirer(source.id, BigDecimal(0)).either
        virementNegatif <- banque.virer(source.id, destination.id, BigDecimal(-1)).either
        retraitExcessif <- banque.retirer(source.id, BigDecimal(11)).either
        virementExcessif <- banque.virer(source.id, destination.id, BigDecimal(11)).either
        memeCompte <- banque.virer(source.id, source.id, montant).either
        cibleInconnue <- banque.virer(source.id, inconnu, montant).either
        sourceInconnue <- banque.virer(inconnu, destination.id, montant).either
        suppression <- banque.supprimer(source.id).either
        comptes <- banque.lister
        historique <- banque.historique
      yield assertTrue(
        depotNegatif == Left(MontantInvalide(BigDecimal(-1))),
        retraitNul == Left(MontantInvalide(BigDecimal(0))),
        virementNegatif == Left(MontantInvalide(BigDecimal(-1))),
        retraitExcessif == Left(SoldeInsuffisant(source.id, montant, BigDecimal(11))),
        virementExcessif == retraitExcessif,
        memeCompte == Left(VirementMemeCompte(source.id)),
        cibleInconnue == Left(CompteIntrouvable(inconnu)),
        sourceInconnue == Left(CompteIntrouvable(inconnu)),
        suppression == Left(SoldeNonNul(source.id, montant)),
        comptes.toSet == Set(source.copy(solde = montant), destination),
        historique == Vector(depot)
      )
    },
    test("refuse les fractions de centime et accepte les zéros décimaux supplémentaires") {
      val fraction = BigDecimal("0.001")
      val montantExact = BigDecimal("1.230")

      for
        banque <- BanqueEnMemoire.creer
        source <- banque.creer("Ada")
        destination <- banque.creer("Grace")
        depot <- banque.deposer(source.id, montantExact)
        depotInvalide <- banque.deposer(source.id, fraction).either
        retraitInvalide <- banque.retirer(source.id, fraction).either
        virementInvalide <- banque.virer(source.id, destination.id, fraction).either
        comptes <- banque.lister
        historique <- banque.historique
      yield assertTrue(
        depotInvalide == Left(MontantInvalide(fraction)),
        retraitInvalide == depotInvalide,
        virementInvalide == depotInvalide,
        comptes == List(source.copy(solde = montantExact), destination),
        historique == Vector(depot)
      )
    },
    test("préserve les décimales au-delà de la précision par défaut de BigDecimal") {
      val montantInitial = BigDecimal("1234567890123456789012345678901234567890")
      val centime = BigDecimal("0.01")

      for
        banque <- BanqueEnMemoire.creer
        source <- banque.creer("Ada")
        destination <- banque.creer("Grace")
        _ <- banque.deposer(source.id, montantInitial)
        _ <- banque.deposer(source.id, centime)
        apresDepot <- banque.lister
        _ <- banque.virer(source.id, destination.id, centime)
        comptes <- banque.lister
      yield assertTrue(
        apresDepot.find(_.id == source.id).exists(_.solde == BigDecimal("1234567890123456789012345678901234567890.01")),
        comptes.toSet == Set(source.copy(solde = montantInitial), destination.copy(solde = centime))
      )
    },
    test("applique atomiquement 1 000 virements concurrents sur les mêmes comptes") {
      val unite = BigDecimal(1)
      val soldeInitial = BigDecimal(600)

      for
        banque <- BanqueEnMemoire.creer
        source <- banque.creer("Ada")
        destination <- banque.creer("Grace")
        _ <- banque.deposer(source.id, soldeInitial)
        resultats <- ZIO.foreachPar(1 to 1000)(_ => banque.virer(source.id, destination.id, unite).either)
        comptes <- banque.lister
        historique <- banque.historique
      yield
        val reussis = resultats.collect { case Right(transaction) => transaction }
        val refus = resultats.collect { case Left(erreur) => erreur }
        val virements = historique.filter(_.typeTransaction == TypeTransaction.Virement)
        assertTrue(
          reussis.size == 600,
          refus.size == 400,
          refus.forall(_ == SoldeInsuffisant(source.id, BigDecimal(0), unite)),
          comptes.forall(_.solde >= 0),
          comptes.map(_.solde).sum == soldeInitial,
          comptes.toSet == Set(source, destination.copy(solde = soldeInitial)),
          historique.size == 601,
          virements.size == 600,
          virements.map(_.id).distinct.size == 600,
          virements.toSet == reussis.toSet
        )
    }
  )
