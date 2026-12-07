package minibanque.api

import java.time.Instant
import java.util.UUID
import minibanque.*
import minibanque.ErreurBanque.*
import zio.*
import zio.http.*
import zio.json.*
import zio.test.*

import DomainCodecs.given

object ApiSpec extends ZIOSpecDefault:
  private val existing = new UUID(0, 1)
  private val other = new UUID(0, 2)
  private val unknown = new UUID(0, 9)
  private val compte = Compte(existing, "Ada", BigDecimal(0))
  private val date = Instant.parse("2025-01-01T00:00:00Z")

  /** Fixed answers, no state: only the HTTP layer is under test. */
  private object Stub extends BanqueService:
    private def transaction(t: TypeTransaction, montant: BigDecimal, source: Option[UUID], dest: Option[UUID]) =
      Transaction(new UUID(1, 1), t, montant, source, dest, date)

    def creer(titulaire: String) =
      if titulaire.isBlank then ZIO.fail(TitulaireInvalide) else ZIO.succeed(compte.copy(titulaire = titulaire))
    def modifier(id: UUID, titulaire: String) =
      if id == existing then ZIO.succeed(compte.copy(titulaire = titulaire)) else ZIO.fail(CompteIntrouvable(id))
    def supprimer(id: UUID) =
      if id == existing then ZIO.unit
      else if id == other then ZIO.fail(SoldeNonNul(id, BigDecimal(5)))
      else ZIO.fail(CompteIntrouvable(id))
    def lister = ZIO.succeed(List(compte))
    def deposer(id: UUID, montant: BigDecimal) =
      if montant <= 0 || montant.scale > 2 then ZIO.fail(MontantInvalide(montant))
      else if id != existing then ZIO.fail(CompteIntrouvable(id))
      else ZIO.succeed(transaction(TypeTransaction.Depot, montant, None, Some(id)))
    def retirer(id: UUID, montant: BigDecimal) =
      if montant > 100 then ZIO.fail(SoldeInsuffisant(id, BigDecimal(100), montant))
      else ZIO.succeed(transaction(TypeTransaction.Retrait, montant, Some(id), None))
    def virer(source: UUID, destination: UUID, montant: BigDecimal) =
      if source == destination then ZIO.fail(VirementMemeCompte(source))
      else ZIO.succeed(transaction(TypeTransaction.Virement, montant, Some(source), Some(destination)))
    def historique = ZIO.succeed(Vector(transaction(TypeTransaction.Depot, BigDecimal(10), None, Some(existing))))

  private val routes = Api(Stub).routes

  private def call(methode: Method, chemin: String, corps: Option[String] = None): ZIO[Any, Throwable, (Status, String)] =
    val base = Request(method = methode, url = URL.decode(chemin).toOption.get)
    val requete = corps.fold(base)(c =>
      base.copy(body = Body.fromString(c)).addHeader(Header.ContentType(MediaType.application.json))
    )
    ZIO.scoped(
      routes.runZIO(requete).flatMap(reponse => reponse.body.asString.map(reponse.status -> _))
    )

  def spec = suite("HTTP API")(
    test("POST /comptes creates an account (201)") {
      call(Method.POST, "/comptes", Some("""{"titulaire":"Grace"}""")).map { case (status, corps) =>
        assertTrue(status == Status.Created, corps.contains("\"titulaire\":\"Grace\""), corps.contains("\"solde\":0"))
      }
    },
    test("POST /comptes with a blank holder returns 400") {
      call(Method.POST, "/comptes", Some("""{"titulaire":" "}""")).map { case (status, corps) =>
        assertTrue(status == Status.BadRequest, corps.contains("invalid_holder"))
      }
    },
    test("POST /comptes with invalid JSON returns 400") {
      call(Method.POST, "/comptes", Some("""{"nom":"x"}""")).map { case (status, body) =>
        assertTrue(status == Status.BadRequest, body.fromJson[HttpError].map(_.error) == Right("invalid_request"))
      }
    },
    test("GET /comptes lists accounts (200)") {
      call(Method.GET, "/comptes").map { case (status, corps) =>
        assertTrue(status == Status.Ok, corps.contains("Ada"))
      }
    },
    test("PUT /comptes/{id} updates the holder, or returns 404") {
      for
        ok <- call(Method.PUT, s"/comptes/$existing", Some("""{"titulaire":"Grace"}"""))
        ko <- call(Method.PUT, s"/comptes/$unknown", Some("""{"titulaire":"Grace"}"""))
      yield assertTrue(ok._1 == Status.Ok, ok._2.contains("Grace"), ko._1 == Status.NotFound, ko._2.contains("account_not_found"))
    },
    test("DELETE /comptes/{id} returns 204, 404 or 409") {
      for
        ok <- call(Method.DELETE, s"/comptes/$existing")
        missing <- call(Method.DELETE, s"/comptes/$unknown")
        nonZero <- call(Method.DELETE, s"/comptes/$other")
      yield assertTrue(ok._1 == Status.NoContent, missing._1 == Status.NotFound, nonZero._1 == Status.Conflict)
    },
    test("an id that is not a UUID returns 400") {
      call(Method.DELETE, "/comptes/pas-un-uuid").map { case (status, _) => assertTrue(status == Status.BadRequest) }
    },
    test("POST /comptes/{id}/depot returns 201, 400 or 404") {
      for
        ok <- call(Method.POST, s"/comptes/$existing/depot", Some("""{"montant":10.5}"""))
        invalid <- call(Method.POST, s"/comptes/$existing/depot", Some("""{"montant":-1}"""))
        missing <- call(Method.POST, s"/comptes/$unknown/depot", Some("""{"montant":10}"""))
      yield assertTrue(
        ok._1 == Status.Created,
        ok._2.contains("\"typeTransaction\":\"Depot\""),
        invalid._1 == Status.BadRequest,
        invalid._2.contains("invalid_amount"),
        missing._1 == Status.NotFound
      )
    },
    test("an amount with a fraction of a cent returns 400 and states the rule") {
      call(Method.POST, s"/comptes/$existing/depot", Some("""{"montant":0.001}""")).map { case (status, body) =>
        assertTrue(status == Status.BadRequest, body.contains("invalid_amount"), body.contains("at most 2 decimal places"))
      }
    },
    test("POST /comptes/{id}/retrait returns 409 when the balance is insufficient") {
      for
        ok <- call(Method.POST, s"/comptes/$existing/retrait", Some("""{"montant":50}"""))
        ko <- call(Method.POST, s"/comptes/$existing/retrait", Some("""{"montant":500}"""))
      yield assertTrue(ok._1 == Status.Created, ko._1 == Status.Conflict, ko._2.contains("insufficient_balance"))
    },
    test("POST /virements returns 201, or 400 for a transfer to the same account") {
      for
        ok <- call(Method.POST, "/virements", Some(s"""{"source":"$existing","destination":"$other","montant":5}"""))
        ko <- call(Method.POST, "/virements", Some(s"""{"source":"$existing","destination":"$existing","montant":5}"""))
        sent = ok._2.fromJson[Transaction].map(t => (t.compteSource, t.compteDest, t.montant))
      yield assertTrue(
        ok._1 == Status.Created,
        sent == Right((Some(existing), Some(other), BigDecimal(5))),
        ko._1 == Status.BadRequest,
        ko._2.fromJson[HttpError].map(_.error) == Right("same_account_transfer")
      )
    },
    test("GET /transactions returns the history") {
      call(Method.GET, "/transactions").map { case (status, corps) =>
        assertTrue(status == Status.Ok, corps.contains("Depot"))
      }
    },
    test("GET /transactions/export returns the history as a CSV file") {
      for
        requete <- ZIO.fromEither(URL.decode("/transactions/export"))
        reponse <- ZIO.scoped(routes.runZIO(Request.get(requete)))
        corps <- reponse.body.asString
      yield assertTrue(
        reponse.status == Status.Ok,
        reponse.header(Header.ContentType).exists(_.mediaType == MediaType.text.csv),
        reponse.rawHeader("Content-Disposition").exists(_.contains("transactions.csv")),
        corps == Rapports.exportCsv(Vector(Transaction(new UUID(1, 1), TypeTransaction.Depot, BigDecimal(10), None, Some(existing), date)))
      )
    },
    test("GET /comptes/top returns the richest accounts, and 400 when n is not positive") {
      for
        ok <- call(Method.GET, "/comptes/top?n=1")
        parDefaut <- call(Method.GET, "/comptes/top")
        invalide <- call(Method.GET, "/comptes/top?n=0")
      yield assertTrue(
        ok._1 == Status.Ok,
        ok._2.contains("Ada"),
        parDefaut._1 == Status.Ok,
        invalide._1 == Status.BadRequest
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
