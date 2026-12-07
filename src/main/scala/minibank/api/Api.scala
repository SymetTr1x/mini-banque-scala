package minibank.api

import minibank.{BankService, Reports}
import sttp.tapir.docs.openapi.OpenAPIDocsOptions
import sttp.tapir.json.zio.jsonBody
import sttp.tapir.server.interceptor.decodefailure.DefaultDecodeFailureHandler
import sttp.tapir.server.model.ValuedEndpointOutput
import sttp.tapir.server.ziohttp.{ZioHttpInterpreter, ZioHttpServerOptions}
import sttp.tapir.swagger.bundle.SwaggerInterpreter
import sttp.tapir.ztapir.*
import zio.Task

/** Binds each endpoint to the service. The service is injected so tests can pass a stub. */
final class Api(service: BankService):
  val endpoints: List[ZServerEndpoint[Any, Any]] = List(
    Endpoints.createAccount.zServerLogic(r => service.create(r.holder).mapError(HttpErrors.fromDomain)),
    Endpoints.listAccounts.zServerLogic(_ => service.listAccounts),
    Endpoints.updateAccount.zServerLogic((id, r) => service.update(id, r.holder).mapError(HttpErrors.fromDomain)),
    Endpoints.deleteAccount.zServerLogic(id => service.delete(id).mapError(HttpErrors.fromDomain)),
    Endpoints.deposit.zServerLogic((id, r) => service.deposit(id, r.amount).mapError(HttpErrors.fromDomain)),
    Endpoints.withdraw.zServerLogic((id, r) => service.withdraw(id, r.amount).mapError(HttpErrors.fromDomain)),
    Endpoints.transfer.zServerLogic(r => service.transfer(r.sourceAccountId, r.destinationAccountId, r.amount).mapError(HttpErrors.fromDomain)),
    Endpoints.history.zServerLogic(_ => service.history),
    Endpoints.exportHistory.zServerLogic(_ => service.history.map(Reports.exportCsv)),
    Endpoints.topAccounts.zServerLogic(n => service.listAccounts.map(Reports.topAccounts(_, n)))
  )

  /** The endpoints plus Swagger UI, ready to be served. */
  val routes =
    // Tapir would otherwise document its own text/plain 400, which this API never sends.
    val docsOptions = OpenAPIDocsOptions.default.copy(defaultDecodeFailureOutput = _ => None)
    val docs = SwaggerInterpreter(openAPIInterpreterOptions = docsOptions)
      .fromServerEndpoints[Task](endpoints, "Mini-bank", "1.0.0")

    // Malformed requests get the same JSON error body as business errors.
    val decodeFailureHandler = DefaultDecodeFailureHandler[Task].response(message =>
      ValuedEndpointOutput(jsonBody[HttpError], HttpError("invalid_request", message))
    )
    val serverOptions = ZioHttpServerOptions.customiseInterceptors[Any].decodeFailureHandler(decodeFailureHandler).options

    ZioHttpInterpreter(serverOptions).toHttp(endpoints ++ docs)
