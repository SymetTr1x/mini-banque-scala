package minibanque

import minibanque.api.Api
import sttp.tapir.server.ziohttp.ZioHttpInterpreter
import sttp.tapir.swagger.bundle.SwaggerInterpreter
import zio.*
import zio.http.Server

/** Starts the API on port 8080, or on the PORT environment variable. Swagger UI is served on /docs. */
object Main extends ZIOAppDefault:
  def run =
    for
      bank <- BanqueEnMemoire.creer
      api = Api(bank)
      docs = SwaggerInterpreter().fromServerEndpoints[Task](api.endpoints, "Mini-banque", "1.0.0")
      routes = ZioHttpInterpreter().toHttp(api.endpoints ++ docs)
      port <- System.env("PORT").map(_.flatMap(_.toIntOption).getOrElse(8080))
      _ <- Console.printLine(s"Listening on http://localhost:$port (Swagger UI: http://localhost:$port/docs)")
      _ <- Server.serve(routes).provide(Server.defaultWithPort(port))
    yield ()
