package minibank.api

import java.time.Instant
import java.util.UUID
import minibank.*
import minibank.BankError.*
import zio.*
import zio.http.*
import zio.json.*
import zio.test.*

import DomainCodecs.given

object ApiSpec extends ZIOSpecDefault:
  private val existing = new UUID(0, 1)
  private val other = new UUID(0, 2)
  private val unknown = new UUID(0, 9)
  private val account = Account(existing, "Ada", BigDecimal(0))
  private val date = Instant.parse("2025-01-01T00:00:00Z")

  /** Fixed answers, no state: only the HTTP layer is under test. */
  private object Stub extends BankService:
    private def transaction(t: TransactionType, amount: BigDecimal, source: Option[UUID], dest: Option[UUID]) =
      Transaction(new UUID(1, 1), t, amount, source, dest, date)

    def create(holder: String) =
      if holder.isBlank then ZIO.fail(InvalidHolder) else ZIO.succeed(account.copy(holder = holder))
    def update(id: UUID, holder: String) =
      if id == existing then ZIO.succeed(account.copy(holder = holder)) else ZIO.fail(AccountNotFound(id))
    def delete(id: UUID) =
      if id == existing then ZIO.unit
      else if id == other then ZIO.fail(NonZeroBalance(id, BigDecimal(5)))
      else ZIO.fail(AccountNotFound(id))
    def listAccounts = ZIO.succeed(List(account))
    def deposit(id: UUID, amount: BigDecimal) =
      if amount <= 0 || amount.bigDecimal.stripTrailingZeros.scale > 2 then ZIO.fail(InvalidAmount(amount))
      else if id != existing then ZIO.fail(AccountNotFound(id))
      else ZIO.succeed(transaction(TransactionType.Deposit, amount, None, Some(id)))
    def withdraw(id: UUID, amount: BigDecimal) =
      if amount > 100 then ZIO.fail(InsufficientFunds(id, BigDecimal(100), amount))
      else ZIO.succeed(transaction(TransactionType.Withdrawal, amount, Some(id), None))
    def transfer(source: UUID, destination: UUID, amount: BigDecimal) =
      if source == destination then ZIO.fail(SameAccountTransfer(source))
      else ZIO.succeed(transaction(TransactionType.Transfer, amount, Some(source), Some(destination)))
    def history = ZIO.succeed(Vector(transaction(TransactionType.Deposit, BigDecimal(10), None, Some(existing))))

  private val routes = Api(Stub).routes

  private def call(method: Method, path: String, body: Option[String] = None): ZIO[Any, Throwable, (Status, String)] =
    val base = Request(method = method, url = URL.decode(path).toOption.get)
    val request = body.fold(base)(c =>
      base.copy(body = Body.fromString(c)).addHeader(Header.ContentType(MediaType.application.json))
    )
    ZIO.scoped(
      routes.runZIO(request).flatMap(response => response.body.asString.map(response.status -> _))
    )

  def spec = suite("HTTP API")(
    test("POST /accounts creates an account (201)") {
      call(Method.POST, "/accounts", Some("""{"holder":"Grace"}""")).map { case (status, body) =>
        assertTrue(status == Status.Created, body.contains("\"holder\":\"Grace\""), body.contains("\"balance\":0"))
      }
    },
    test("POST /accounts with a blank holder returns 400") {
      call(Method.POST, "/accounts", Some("""{"holder":" "}""")).map { case (status, body) =>
        assertTrue(status == Status.BadRequest, body.contains("invalid_holder"))
      }
    },
    test("POST /accounts with invalid JSON returns 400") {
      call(Method.POST, "/accounts", Some("""{"name":"x"}""")).map { case (status, body) =>
        assertTrue(status == Status.BadRequest, body.fromJson[HttpError].map(_.error) == Right("invalid_request"))
      }
    },
    test("GET /accounts lists accounts (200)") {
      call(Method.GET, "/accounts").map { case (status, body) =>
        assertTrue(status == Status.Ok, body.contains("Ada"))
      }
    },
    test("PUT /accounts/{id} updates the holder, or returns 404") {
      for
        ok <- call(Method.PUT, s"/accounts/$existing", Some("""{"holder":"Grace"}"""))
        ko <- call(Method.PUT, s"/accounts/$unknown", Some("""{"holder":"Grace"}"""))
      yield assertTrue(ok._1 == Status.Ok, ok._2.contains("Grace"), ko._1 == Status.NotFound, ko._2.contains("account_not_found"))
    },
    test("DELETE /accounts/{id} returns 204, 404 or 409") {
      for
        ok <- call(Method.DELETE, s"/accounts/$existing")
        missing <- call(Method.DELETE, s"/accounts/$unknown")
        nonZero <- call(Method.DELETE, s"/accounts/$other")
      yield assertTrue(ok._1 == Status.NoContent, missing._1 == Status.NotFound, nonZero._1 == Status.Conflict)
    },
    test("an id that is not a UUID returns 400") {
      call(Method.DELETE, "/accounts/not-a-uuid").map { case (status, _) => assertTrue(status == Status.BadRequest) }
    },
    test("POST /accounts/{id}/deposit returns 201, 400 or 404") {
      for
        ok <- call(Method.POST, s"/accounts/$existing/deposit", Some("""{"amount":10.5}"""))
        invalid <- call(Method.POST, s"/accounts/$existing/deposit", Some("""{"amount":-1}"""))
        missing <- call(Method.POST, s"/accounts/$unknown/deposit", Some("""{"amount":10}"""))
      yield assertTrue(
        ok._1 == Status.Created,
        ok._2.contains("\"transactionType\":\"Deposit\""),
        invalid._1 == Status.BadRequest,
        invalid._2.contains("invalid_amount"),
        missing._1 == Status.NotFound
      )
    },
    test("an amount with a fraction of a cent returns 400 and states the rule") {
      call(Method.POST, s"/accounts/$existing/deposit", Some("""{"amount":0.001}""")).map { case (status, body) =>
        assertTrue(status == Status.BadRequest, body.contains("invalid_amount"), body.contains("representable in whole cents"))
      }
    },
    test("POST /accounts/{id}/withdrawal returns 409 when the balance is insufficient") {
      for
        ok <- call(Method.POST, s"/accounts/$existing/withdrawal", Some("""{"amount":50}"""))
        ko <- call(Method.POST, s"/accounts/$existing/withdrawal", Some("""{"amount":500}"""))
      yield assertTrue(ok._1 == Status.Created, ko._1 == Status.Conflict, ko._2.contains("insufficient_balance"))
    },
    test("POST /transfers returns 201, or 400 for a transfer to the same account") {
      for
        ok <- call(Method.POST, "/transfers", Some(s"""{"sourceAccountId":"$existing","destinationAccountId":"$other","amount":5}"""))
        ko <- call(Method.POST, "/transfers", Some(s"""{"sourceAccountId":"$existing","destinationAccountId":"$existing","amount":5}"""))
        sent = ok._2.fromJson[Transaction].map(t => (t.sourceAccountId, t.destinationAccountId, t.amount))
      yield assertTrue(
        ok._1 == Status.Created,
        sent == Right((Some(existing), Some(other), BigDecimal(5))),
        ko._1 == Status.BadRequest,
        ko._2.fromJson[HttpError].map(_.error) == Right("same_account_transfer")
      )
    },
    test("GET /transactions returns the history") {
      call(Method.GET, "/transactions").map { case (status, body) =>
        assertTrue(status == Status.Ok, body.contains("Deposit"))
      }
    },
    test("GET /transactions/export returns the history as a CSV file") {
      for
        request <- ZIO.fromEither(URL.decode("/transactions/export"))
        response <- ZIO.scoped(routes.runZIO(Request.get(request)))
        body <- response.body.asString
      yield assertTrue(
        response.status == Status.Ok,
        response.header(Header.ContentType).exists(_.mediaType == MediaType.text.csv),
        response.rawHeader("Content-Disposition").exists(_.contains("transactions.csv")),
        body == Reports.exportCsv(Vector(Transaction(new UUID(1, 1), TransactionType.Deposit, BigDecimal(10), None, Some(existing), date)))
      )
    },
    test("GET /accounts/top returns the richest accounts, and 400 when n is not positive") {
      for
        ok <- call(Method.GET, "/accounts/top?n=1")
        byDefault <- call(Method.GET, "/accounts/top")
        invalid <- call(Method.GET, "/accounts/top?n=0")
      yield assertTrue(
        ok._1 == Status.Ok,
        ok._2.contains("Ada"),
        byDefault._1 == Status.Ok,
        invalid._1 == Status.BadRequest
      )
    },
    test("the OpenAPI contract declares the error statuses as JSON HttpError") {
      call(Method.GET, "/docs/docs.yaml").map { case (status, yaml) =>
        assertTrue(
          status == Status.Ok,
          yaml.contains("'404':"),
          yaml.contains("'409':"),
          !yaml.contains("text/plain"),
          !yaml.contains("default:\n")
        )
      }
    }
  )
