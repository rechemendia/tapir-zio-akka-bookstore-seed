package com.example.server

import akka.actor.typed.ActorSystem
import akka.actor.typed.scaladsl.Behaviors
import akka.http.scaladsl.Http
import com.example.books.infrastructure.http.BookRoutes
import com.example.config.AppConfig
import zio._

object HttpServer {

  val actorSystemLayer: ZLayer[Any, Throwable, ActorSystem[Nothing]] =
    ZLayer.scoped(
      ZIO.acquireRelease(ZIO.attempt(ActorSystem[Nothing](Behaviors.empty, "bookstore")))(system =>
        ZIO.logInfo("Terminating actor system") *>
          ZIO
            .attempt {
              system.terminate()
              system.whenTerminated
            }
            .flatMap(f => ZIO.fromFuture(_ => f))
            .ignore
      )
    )

  val layer
      : ZLayer[BookRoutes with AppConfig with ActorSystem[Nothing], Throwable, Http.ServerBinding] =
    ZLayer.scoped(
      for {
        system <- ZIO.service[ActorSystem[Nothing]]
        config <- ZIO.service[AppConfig]
        routes <- ZIO.service[BookRoutes]
        binding <- ZIO.acquireRelease(
          ZIO.fromFuture { _ =>
            implicit val classic: akka.actor.ClassicActorSystemProvider = system
            Http().newServerAt(config.http.host, config.http.port).bind(routes.routes)
          }
        )(binding =>
          ZIO.logInfo("Unbinding HTTP server") *>
            ZIO.fromFuture(_ => binding.unbind()).ignore
        )
        _ <- ZIO.logInfo(s"Server online at http://${config.http.host}:${config.http.port}/")
      } yield binding
    )
}
