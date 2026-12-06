package minibanque.api

import java.util.UUID
import minibanque.{Compte, Transaction}
import sttp.model.{HeaderNames, MediaType, StatusCode}
import sttp.tapir.*
import sttp.tapir.json.zio.jsonBody

import DomainCodecs.given

/** Endpoint descriptions only. They drive both the routes and the OpenAPI contract. */
object Endpoints:
  private val base = endpoint.errorOut(statusCode.and(jsonBody[HttpError]))

  private val accounts = base.in("comptes").tag("Accounts")
  private val accountId = path[UUID]("id").description("Account identifier")

  val createAccount =
    accounts.post
      .summary("Create an account with a zero balance")
      .in(jsonBody[CreateAccount])
      .out(statusCode(StatusCode.Created).and(jsonBody[Compte]))

  val listAccounts =
    accounts.get
      .summary("List all accounts")
      .out(jsonBody[List[Compte]])

  val updateAccount =
    accounts.put
      .summary("Change the holder of an account")
      .in(accountId)
      .in(jsonBody[UpdateAccount])
      .out(jsonBody[Compte])

  val deleteAccount =
    accounts.delete
      .summary("Delete an account, which must have a zero balance")
      .in(accountId)
      .out(statusCode(StatusCode.NoContent))

  val deposit =
    accounts.post
      .summary("Deposit money into an account")
      .in(accountId / "depot")
      .in(jsonBody[AmountRequest])
      .out(statusCode(StatusCode.Created).and(jsonBody[Transaction]))

  val withdraw =
    accounts.post
      .summary("Withdraw money from an account")
      .in(accountId / "retrait")
      .in(jsonBody[AmountRequest])
      .out(statusCode(StatusCode.Created).and(jsonBody[Transaction]))

  val transfer =
    base.post
      .tag("Operations")
      .in("virements")
      .summary("Atomically transfer money between two accounts")
      .in(jsonBody[TransferRequest])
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
      .out(jsonBody[List[Compte]])

  /** Tapir has no built-in CSV format. This one sets the response and OpenAPI content type to text/csv. */
  private object Csv extends CodecFormat:
    val mediaType: MediaType = MediaType.TextCsv.charset("UTF-8")
