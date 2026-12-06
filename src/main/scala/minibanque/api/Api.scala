package minibanque.api

import minibanque.{BanqueService, Rapports}
import sttp.tapir.ztapir.*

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
    Endpoints.exportHistory.zServerLogic(_ => service.historique.map(Rapports.exporterCsv)),
    Endpoints.topAccounts.zServerLogic(n => service.lister.map(Rapports.topComptes(_, n)))
  )
