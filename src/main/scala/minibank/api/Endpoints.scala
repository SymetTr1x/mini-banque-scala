package minibank.api

import java.util.UUID
import minibank.{Account, Transaction}
import sttp.model.{HeaderNames, MediaType, StatusCode}
import sttp.tapir.*
import sttp.tapir.json.zio.jsonBody

import DomainCodecs.given

/** Endpoint descriptions only. They drive both the routes and the OpenAPI contract. */
object Endpoints:
  private val base = endpoint
  private val accounts = base.in("accounts").tag("Accounts")
  private val accountId = path[UUID]("id").description("Account identifier")

  /** Every status listed here shows up in the OpenAPI contract with the `HttpError` body. */
  private def errors(codes: StatusCode*) =
    codes.foldLeft(statusCode)((output, code) => output.description(code, reason(code))).and(jsonBody[HttpError])

  private def reason(code: StatusCode): String = code match
    case StatusCode.NotFound => "Account not found"
    case StatusCode.Conflict => "The current balance does not allow the operation"
    case _                   => "Invalid request"

  val createAccount =
    accounts.post
      .summary("Create an account with a zero balance")
      .in(jsonBody[CreateAccount])
      .errorOut(errors(StatusCode.BadRequest))
      .out(statusCode(StatusCode.Created).and(jsonBody[Account]))

  val listAccounts =
    accounts.get
      .summary("List all accounts")
      .out(jsonBody[List[Account]])

  val updateAccount =
    accounts.put
      .summary("Change the holder of an account")
      .in(accountId)
      .in(jsonBody[UpdateAccount])
      .errorOut(errors(StatusCode.BadRequest, StatusCode.NotFound))
      .out(jsonBody[Account])

  val deleteAccount =
    accounts.delete
      .summary("Delete an account, which must have a zero balance")
      .in(accountId)
      .errorOut(errors(StatusCode.BadRequest, StatusCode.NotFound, StatusCode.Conflict))
      .out(statusCode(StatusCode.NoContent))

  val deposit =
    accounts.post
      .summary("Deposit money into an account")
      .in(accountId / "deposit")
      .in(jsonBody[AmountRequest])
      .errorOut(errors(StatusCode.BadRequest, StatusCode.NotFound))
      .out(statusCode(StatusCode.Created).and(jsonBody[Transaction]))

  val withdraw =
    accounts.post
      .summary("Withdraw money from an account")
      .in(accountId / "withdrawal")
      .in(jsonBody[AmountRequest])
      .errorOut(errors(StatusCode.BadRequest, StatusCode.NotFound, StatusCode.Conflict))
      .out(statusCode(StatusCode.Created).and(jsonBody[Transaction]))

  val transfer =
    base.post
      .tag("Operations")
      .in("transfers")
      .summary("Atomically transfer money between two accounts")
      .in(jsonBody[TransferRequest])
      .errorOut(errors(StatusCode.BadRequest, StatusCode.NotFound, StatusCode.Conflict))
      .out(statusCode(StatusCode.Created).and(jsonBody[Transaction]))

  val history =
    base.get
      .tag("Operations")
      .in("transactions")
      .summary("Successful operations, in the order they were applied")
      .out(jsonBody[Vector[Transaction]])

  val exportHistory =
    base.get
      .tag("Operations")
      .in("transactions" / "export")
      .summary("Export the history as CSV, one successful operation per line")
      .out(stringBodyUtf8AnyFormat(Codec.string.format(Csv)))
      .out(header(HeaderNames.ContentDisposition, "attachment; filename=\"transactions.csv\""))

  val topAccounts =
    accounts.get
      .summary("The n accounts with the highest balance, highest first")
      .in("top")
      .in(query[Int]("n").default(10).validate(Validator.min(1)).description("Number of accounts, at least 1"))
      .errorOut(errors(StatusCode.BadRequest))
      .out(jsonBody[List[Account]])

  /** Tapir has no built-in CSV format. This one sets the response and OpenAPI content type to text/csv. */
  private object Csv extends CodecFormat:
    val mediaType: MediaType = MediaType.TextCsv.charset("UTF-8")
