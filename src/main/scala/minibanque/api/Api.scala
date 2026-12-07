package minibanque.api

import minibanque.{BanqueService, Rapports}
import sttp.tapir.docs.openapi.OpenAPIDocsOptions
import sttp.tapir.json.zio.jsonBody
import sttp.tapir.server.interceptor.decodefailure.DefaultDecodeFailureHandler
import sttp.tapir.server.model.ValuedEndpointOutput
import sttp.tapir.server.ziohttp.{ZioHttpInterpreter, ZioHttpServerOptions}
import sttp.tapir.swagger.bundle.SwaggerInterpreter
import sttp.tapir.ztapir.*
import zio.Task

/** Binds each endpoint to the service. The service is injected so tests can pass a stub. */
final class Api(service: BanqueService):
  val endpoints: List[ZServerEndpoint[Any, Any]] = List(
    Endpoints.createAccount.zServerLogic(r => service.creer(r.titulaire).mapError(HttpErrors.fromDomain)),
    Endpoints.listAccounts.zServerLogic(_ => service.lister),
    Endpoints.updateAccount.zServerLogic((id, r) => service.modifier(id, r.titulaire).mapError(HttpErrors.fromDomain)),
    Endpoints.deleteAccount.zServerLogic(id => service.supprimer(id).mapError(HttpErrors.fromDomain)),
    Endpoints.deposit.zServerLogic((id, r) => service.deposer(id, r.montant).mapError(HttpErrors.fromDomain)),
    Endpoints.withdraw.zServerLogic((id, r) => service.retirer(id, r.montant).mapError(HttpErrors.fromDomain)),
    Endpoints.transfer.zServerLogic(r => service.virer(r.source, r.destination, r.montant).mapError(HttpErrors.fromDomain)),
    Endpoints.history.zServerLogic(_ => service.historique),
    Endpoints.exportHistory.zServerLogic(_ => service.historique.map(Rapports.exportCsv)),
    Endpoints.topAccounts.zServerLogic(n => service.lister.map(Rapports.topAccounts(_, n)))
  )

  /** The endpoints plus Swagger UI, ready to be served. */
  val routes =
    // Tapir would otherwise document its own text/plain 400, which this API never sends.
    val docsOptions = OpenAPIDocsOptions.default.copy(defaultDecodeFailureOutput = _ => None)
    val docs = SwaggerInterpreter(openAPIInterpreterOptions = docsOptions)
      .fromServerEndpoints[Task](endpoints, "Mini-banque", "1.0.0")

    // Malformed requests get the same JSON error body as business errors.
    val decodeFailureHandler = DefaultDecodeFailureHandler[Task].response(message =>
      ValuedEndpointOutput(jsonBody[HttpError], HttpError("invalid_request", message))
    )
    val serverOptions = ZioHttpServerOptions.customiseInterceptors[Any].decodeFailureHandler(decodeFailureHandler).options

    ZioHttpInterpreter(serverOptions).toHttp(endpoints ++ docs)
