package minibanque

import minibanque.api.Api
import zio.*
import zio.http.Server

/** Starts the API on port 8080, or on the PORT environment variable. Swagger UI is served on /docs. */
object Main extends ZIOAppDefault:
  def run =
    for
      bank <- BanqueEnMemoire.creer
      routes = Api(bank).routes
      port <- System.env("PORT").map(_.flatMap(_.toIntOption).getOrElse(8080))
      _ <- Console.printLine(s"Listening on http://localhost:$port (Swagger UI: http://localhost:$port/docs)")
      _ <- Server.serve(routes).provide(Server.defaultWithPort(port))
    yield ()
