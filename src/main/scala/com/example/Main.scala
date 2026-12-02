package com.example

import akka.http.scaladsl.Http
import com.example.books.application.BookService
import com.example.books.infrastructure.actors.BookActors
import com.example.books.infrastructure.http.BookRoutes
import com.example.books.infrastructure.repository.InMemoryBookRepository
import com.example.config.AppConfig
import com.example.server.HttpServer
import zio._
import zio.config.typesafe.TypesafeConfigProvider
import zio.logging.backend.SLF4J

object Main extends ZIOAppDefault {

  override val bootstrap: ZLayer[ZIOAppArgs, Any, Any] =
    Runtime.removeDefaultLoggers >>> SLF4J.slf4j ++
      Runtime.setConfigProvider(TypesafeConfigProvider.fromResourcePath().kebabCase)

  def run: ZIO[Any, Any, Nothing] =
    (ZIO.service[Http.ServerBinding] *> ZIO.never).provide(
      AppConfig.layer,
      InMemoryBookRepository.layer,
      BookService.layer,
      BookActors.layer,
      BookRoutes.layer,
      HttpServer.actorSystemLayer,
      HttpServer.layer
    )
}
