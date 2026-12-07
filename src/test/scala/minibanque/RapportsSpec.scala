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
    suite("exportCsv")(
      test("an empty history contains only the header") {
        assertTrue(Rapports.exportCsv(Vector.empty) == "id,type,montant,compteSource,compteDest,date\n")
      },
      test("writes one line per transaction in the order received, with empty fields for missing accounts") {
        val history = Vector(
          transaction(1, TypeTransaction.Depot, "100", None, Some(a)),
          transaction(2, TypeTransaction.Retrait, "20.50", Some(a), None),
          transaction(3, TypeTransaction.Virement, "30", Some(a), Some(b))
        )
        val expected =
          """id,type,montant,compteSource,compteDest,date
            |00000000-0000-0001-0000-000000000001,Depot,100,,00000000-0000-0000-0000-000000000001,2026-12-06T10:15:30Z
            |00000000-0000-0001-0000-000000000002,Retrait,20.50,00000000-0000-0000-0000-000000000001,,2026-12-06T10:15:30Z
            |00000000-0000-0001-0000-000000000003,Virement,30,00000000-0000-0000-0000-000000000001,00000000-0000-0000-0000-000000000002,2026-12-06T10:15:30Z
            |""".stripMargin
        assertTrue(Rapports.exportCsv(history) == expected)
      },
      test("never uses scientific notation for amounts") {
        val csv = Rapports.exportCsv(
          Vector(
            transaction(1, TypeTransaction.Depot, "1E+3", None, Some(a)),
            transaction(2, TypeTransaction.Depot, "0.0000001", None, Some(a))
          )
        )
        val amounts = csv.linesIterator.drop(1).map(_.split(",", -1)(2)).toList
        assertTrue(amounts == List("1000", "0.0000001"))
      },
      test("every line has as many columns as the header") {
        val csv = Rapports.exportCsv(
          Vector(
            transaction(1, TypeTransaction.Depot, "1", None, Some(a)),
            transaction(2, TypeTransaction.Retrait, "1", Some(a), None)
          )
        )
        assertTrue(csv.linesIterator.forall(_.split(",", -1).length == 6))
      }
    ),
    suite("topAccounts")(
      test("sorts by descending balance and keeps the first n") {
        val accounts = List(
          Compte(a, "Ada", BigDecimal(10)),
          Compte(b, "Grace", BigDecimal(300)),
          Compte(c, "Alan", BigDecimal("42.5"))
        )
        assertTrue(Rapports.topAccounts(accounts, 2).map(_.id) == List(b, c))
      },
      test("returns all accounts when n exceeds their number") {
        val accounts = List(Compte(a, "Ada", BigDecimal(1)), Compte(b, "Grace", BigDecimal(2)))
        assertTrue(Rapports.topAccounts(accounts, 10).map(_.id) == List(b, a))
      },
      test("returns an empty list when n is zero or negative, or when there are no accounts") {
        val accounts = List(Compte(a, "Ada", BigDecimal(1)))
        assertTrue(
          Rapports.topAccounts(accounts, 0).isEmpty,
          Rapports.topAccounts(accounts, -3).isEmpty,
          Rapports.topAccounts(Nil, 5).isEmpty
        )
      },
      test("breaks balance ties by holder then by id, whatever the input order") {
        val accounts = List(
          Compte(c, "Bob", BigDecimal(5)),
          Compte(b, "Ada", BigDecimal(5)),
          Compte(a, "Bob", BigDecimal(5))
        )
        val expected = List(b, a, c)
        assertTrue(
          Rapports.topAccounts(accounts, 3).map(_.id) == expected,
          Rapports.topAccounts(accounts.reverse, 3).map(_.id) == expected
        )
      },
      test("compares balances numerically, whatever their scale") {
        val accounts = List(Compte(a, "Ada", BigDecimal("9.99")), Compte(b, "Grace", BigDecimal("10.0")))
        assertTrue(Rapports.topAccounts(accounts, 1).map(_.id) == List(b))
      }
    )
  )
