package minibanque

import java.time.Instant
import java.util.UUID
import zio.test.{ZIOSpecDefault, assertTrue, suite, test}

object RapportsSpec extends ZIOSpecDefault:
  private val a = new UUID(0, 1)
  private val b = new UUID(0, 2)
  private val c = new UUID(0, 3)
  private val date = Instant.parse("2026-12-06T10:15:30Z")

  private def transaction(n: Long, t: TypeTransaction, montant: String, source: Option[UUID], dest: Option[UUID]) =
    Transaction(new UUID(1, n), t, BigDecimal(montant), source, dest, date)

  def spec = suite("Rapports")(
    suite("exporterCsv")(
      test("un historique vide ne contient que l'en-tête") {
        assertTrue(Rapports.exporterCsv(Vector.empty) == "id,type,montant,compteSource,compteDest,date\n")
      },
      test("écrit une ligne par transaction dans l'ordre reçu, avec des champs vides pour les comptes absents") {
        val historique = Vector(
          transaction(1, TypeTransaction.Depot, "100", None, Some(a)),
          transaction(2, TypeTransaction.Retrait, "20.50", Some(a), None),
          transaction(3, TypeTransaction.Virement, "30", Some(a), Some(b))
        )
        val attendu =
          """id,type,montant,compteSource,compteDest,date
            |00000000-0000-0001-0000-000000000001,Depot,100,,00000000-0000-0000-0000-000000000001,2026-12-06T10:15:30Z
            |00000000-0000-0001-0000-000000000002,Retrait,20.50,00000000-0000-0000-0000-000000000001,,2026-12-06T10:15:30Z
            |00000000-0000-0001-0000-000000000003,Virement,30,00000000-0000-0000-0000-000000000001,00000000-0000-0000-0000-000000000002,2026-12-06T10:15:30Z
            |""".stripMargin
        assertTrue(Rapports.exporterCsv(historique) == attendu)
      },
      test("n'utilise jamais la notation scientifique pour les montants") {
        val csv = Rapports.exporterCsv(
          Vector(
            transaction(1, TypeTransaction.Depot, "1E+3", None, Some(a)),
            transaction(2, TypeTransaction.Depot, "0.0000001", None, Some(a))
          )
        )
        val montants = csv.linesIterator.drop(1).map(_.split(",", -1)(2)).toList
        assertTrue(montants == List("1000", "0.0000001"))
      },
      test("chaque ligne a autant de colonnes que l'en-tête") {
        val csv = Rapports.exporterCsv(
          Vector(
            transaction(1, TypeTransaction.Depot, "1", None, Some(a)),
            transaction(2, TypeTransaction.Retrait, "1", Some(a), None)
          )
        )
        assertTrue(csv.linesIterator.forall(_.split(",", -1).length == 6))
      }
    ),
    suite("topComptes")(
      test("trie par solde décroissant et garde les n premiers") {
        val comptes = List(
          Compte(a, "Ada", BigDecimal(10)),
          Compte(b, "Grace", BigDecimal(300)),
          Compte(c, "Alan", BigDecimal("42.5"))
        )
        assertTrue(Rapports.topComptes(comptes, 2).map(_.id) == List(b, c))
      },
      test("renvoie tous les comptes si n dépasse leur nombre") {
        val comptes = List(Compte(a, "Ada", BigDecimal(1)), Compte(b, "Grace", BigDecimal(2)))
        assertTrue(Rapports.topComptes(comptes, 10).map(_.id) == List(b, a))
      },
      test("renvoie une liste vide si n est nul ou négatif, ou s'il n'y a aucun compte") {
        val comptes = List(Compte(a, "Ada", BigDecimal(1)))
        assertTrue(
          Rapports.topComptes(comptes, 0).isEmpty,
          Rapports.topComptes(comptes, -3).isEmpty,
          Rapports.topComptes(Nil, 5).isEmpty
        )
      },
      test("départage les soldes égaux par titulaire puis par identifiant, quel que soit l'ordre d'entrée") {
        val comptes = List(
          Compte(c, "Bob", BigDecimal(5)),
          Compte(b, "Ada", BigDecimal(5)),
          Compte(a, "Bob", BigDecimal(5))
        )
        val attendu = List(b, a, c)
        assertTrue(
          Rapports.topComptes(comptes, 3).map(_.id) == attendu,
          Rapports.topComptes(comptes.reverse, 3).map(_.id) == attendu
        )
      },
      test("compare les soldes numériquement, quelle que soit leur échelle") {
        val comptes = List(Compte(a, "Ada", BigDecimal("9.99")), Compte(b, "Grace", BigDecimal("10.0")))
        assertTrue(Rapports.topComptes(comptes, 1).map(_.id) == List(b))
      }
    )
  )
