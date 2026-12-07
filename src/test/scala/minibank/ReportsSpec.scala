package minibank

import java.time.Instant
import java.util.UUID
import zio.test.{ZIOSpecDefault, assertTrue, suite, test}

object RapportsSpec extends ZIOSpecDefault:
  private val a = new UUID(0, 1)
  private val b = new UUID(0, 2)
  private val c = new UUID(0, 3)
  private val date = Instant.parse("2026-12-06T10:15:30Z")

  private def transaction(n: Long, t: TransactionType, amount: String, source: Option[UUID], dest: Option[UUID]) =
    Transaction(new UUID(1, n), t, BigDecimal(amount), source, dest, date)

  def spec = suite("Reports")(
    suite("exportCsv")(
      test("an empty history contains only the header") {
        assertTrue(Reports.exportCsv(Vector.empty) == "id,type,amount,sourceAccountId,destinationAccountId,timestamp\n")
      },
      test("writes one line per transaction in the order received, with empty fields for missing accounts") {
        val history = Vector(
          transaction(1, TransactionType.Deposit, "100", None, Some(a)),
          transaction(2, TransactionType.Withdrawal, "20.50", Some(a), None),
          transaction(3, TransactionType.Transfer, "30", Some(a), Some(b))
        )
        val expected =
          """id,type,amount,sourceAccountId,destinationAccountId,timestamp
            |00000000-0000-0001-0000-000000000001,Deposit,100,,00000000-0000-0000-0000-000000000001,2026-12-06T10:15:30Z
            |00000000-0000-0001-0000-000000000002,Withdrawal,20.50,00000000-0000-0000-0000-000000000001,,2026-12-06T10:15:30Z
            |00000000-0000-0001-0000-000000000003,Transfer,30,00000000-0000-0000-0000-000000000001,00000000-0000-0000-0000-000000000002,2026-12-06T10:15:30Z
            |""".stripMargin
        assertTrue(Reports.exportCsv(history) == expected)
      },
      test("never uses scientific notation for amounts") {
        val csv = Reports.exportCsv(
          Vector(
            transaction(1, TransactionType.Deposit, "1E+3", None, Some(a)),
            transaction(2, TransactionType.Deposit, "0.0000001", None, Some(a))
          )
        )
        val amounts = csv.linesIterator.drop(1).map(_.split(",", -1)(2)).toList
        assertTrue(amounts == List("1000", "0.0000001"))
      },
      test("every line has as many columns as the header") {
        val csv = Reports.exportCsv(
          Vector(
            transaction(1, TransactionType.Deposit, "1", None, Some(a)),
            transaction(2, TransactionType.Withdrawal, "1", Some(a), None)
          )
        )
        assertTrue(csv.linesIterator.forall(_.split(",", -1).length == 6))
      }
    ),
    suite("topAccounts")(
      test("sorts by descending balance and keeps the first n") {
        val accounts = List(
          Account(a, "Ada", BigDecimal(10)),
          Account(b, "Grace", BigDecimal(300)),
          Account(c, "Alan", BigDecimal("42.5"))
        )
        assertTrue(Reports.topAccounts(accounts, 2).map(_.id) == List(b, c))
      },
      test("returns all accounts when n exceeds their number") {
        val accounts = List(Account(a, "Ada", BigDecimal(1)), Account(b, "Grace", BigDecimal(2)))
        assertTrue(Reports.topAccounts(accounts, 10).map(_.id) == List(b, a))
      },
      test("returns an empty list when n is zero or negative, or when there are no accounts") {
        val accounts = List(Account(a, "Ada", BigDecimal(1)))
        assertTrue(
          Reports.topAccounts(accounts, 0).isEmpty,
          Reports.topAccounts(accounts, -3).isEmpty,
          Reports.topAccounts(Nil, 5).isEmpty
        )
      },
      test("breaks balance ties by holder then by id, whatever the input order") {
        val accounts = List(
          Account(c, "Bob", BigDecimal(5)),
          Account(b, "Ada", BigDecimal(5)),
          Account(a, "Bob", BigDecimal(5))
        )
        val expected = List(b, a, c)
        assertTrue(
          Reports.topAccounts(accounts, 3).map(_.id) == expected,
          Reports.topAccounts(accounts.reverse, 3).map(_.id) == expected
        )
      },
      test("compares balances numerically, whatever their scale") {
        val accounts = List(Account(a, "Ada", BigDecimal("9.99")), Account(b, "Grace", BigDecimal("10.0")))
        assertTrue(Reports.topAccounts(accounts, 1).map(_.id) == List(b))
      }
    )
  )
