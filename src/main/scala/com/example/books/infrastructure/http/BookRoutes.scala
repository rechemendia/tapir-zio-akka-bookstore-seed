package com.example.books.infrastructure.http

import akka.http.scaladsl.server.Route
import com.example.books.application.BookService
import com.example.books.domain.BookError
import com.example.books.infrastructure.actors.BookActors
import com.example.config.AppConfig
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.{FiniteDuration, SECONDS}
import sttp.model.StatusCode
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.akkahttp.AkkaHttpServerInterpreter
import sttp.tapir.swagger.bundle.SwaggerInterpreter
import zio._

final case class BookRoutes(
    service: BookService,
    actors: BookActors,
    middleware: Middleware,
    executionContext: ExecutionContext
) {

  private implicit val ec: ExecutionContext = executionContext
  private val runtime = middleware.runtime

  private type ApiResult[A] = Future[Either[(StatusCode, ErrorBody), A]]

  val serverEndpoints: List[ServerEndpoint[Any, Future]] = List(
    BookEndpoints.health.serverLogic[Future](_ => Future.successful(Right(HealthResponse("ok")))),
    BookEndpoints.list.serverLogic[Future](title => handle(service.list(title))),
    BookEndpoints.create.serverLogic[Future](body => handle(service.create(body))),
    BookEndpoints.find.serverLogic[Future](id => handle(service.get(id))),
    BookEndpoints.update.serverLogic[Future] { case (id, body) =>
      handle(service.update(id, body))
    },
    BookEndpoints.remove.serverLogic[Future](id => handle(service.delete(id))),
    BookEndpoints.stats.serverLogic[Future](_ =>
      runFuture(actors.currentStats.map(s => Right(StatsResponse(s.created, s.updated, s.deleted))))
    ),
    BookEndpoints.registerWebhook.serverLogic[Future](request =>
      handle(actors.register(request.url).as(request))
    ),
    BookEndpoints.listWebhooks.serverLogic[Future](_ =>
      runFuture(actors.subscribers.map(urls => Right(urls.toList.sorted.map(WebhookRequest(_)))))
    )
  )

  private val docs: List[ServerEndpoint[Any, Future]] =
    SwaggerInterpreter().fromServerEndpoints[Future](serverEndpoints, "Bookstore API", "1.0.0")

  val routes: Route =
    middleware(AkkaHttpServerInterpreter().toRoute(serverEndpoints ++ docs))

  private def handle[A](effect: IO[BookError, A]): ApiResult[A] =
    runFuture(effect.mapError(toApiError).either)

  private def toApiError(error: BookError): (StatusCode, ErrorBody) = {
    val status = error match {
      case _: BookError.NotFound      => StatusCode.NotFound
      case _: BookError.Validation    => StatusCode.BadRequest
      case _: BookError.AlreadyExists => StatusCode.Conflict
    }
    status -> ErrorBody(error.message)
  }

  private def runFuture[A](effect: UIO[A]): Future[A] =
    Unsafe.unsafe(implicit u => runtime.unsafe.runToFuture(effect))
}

object BookRoutes {
  val layer: ZLayer[BookService with BookActors with AppConfig, Nothing, BookRoutes] =
    ZLayer.fromZIO(
      for {
        service <- ZIO.service[BookService]
        actors <- ZIO.service[BookActors]
        config <- ZIO.service[AppConfig]
        runtime <- ZIO.runtime[Any]
        executor <- ZIO.executor
      } yield BookRoutes(
        service,
        actors,
        Middleware(runtime, FiniteDuration(config.http.requestTimeoutSeconds.toLong, SECONDS)),
        executor.asExecutionContext
      )
    )
}
