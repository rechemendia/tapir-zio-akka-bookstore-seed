package com.example.books.infrastructure.http

import akka.http.scaladsl.model._
import akka.http.scaladsl.server._
import akka.http.scaladsl.server.Directives._
import scala.concurrent.duration._
import zio._
import zio.json._
import BookJson._

final case class Middleware(runtime: Runtime[Any], requestTimeout: FiniteDuration) {

  private def jsonError(status: StatusCode, message: String): StandardRoute =
    complete(
      HttpResponse(
        status,
        entity = HttpEntity(ContentTypes.`application/json`, ErrorBody(message).toJson)
      )
    )

  private val exceptionHandler = ExceptionHandler { case throwable =>
    extractUri { uri =>
      unsafeRun(ZIO.logErrorCause(s"Unhandled error on $uri", Cause.fail(throwable)))
      jsonError(StatusCodes.InternalServerError, "Internal server error")
    }
  }

  private val rejectionHandler = RejectionHandler
    .newBuilder()
    .handleNotFound(jsonError(StatusCodes.NotFound, "Resource not found"))
    .result()
    .withFallback(RejectionHandler.default)

  private val logRequests: Directive0 =
    extractRequest.flatMap { request =>
      val start = java.lang.System.nanoTime()
      val requestId = java.util.UUID.randomUUID().toString
      mapResponse { response =>
        val millis = (java.lang.System.nanoTime() - start) / 1000000
        unsafeRun(
          ZIO.logAnnotate("requestId", requestId)(
            ZIO.logInfo(
              s"${request.method.value} ${request.uri.path} -> ${response.status.intValue} (${millis}ms)"
            )
          )
        )
        response
      }
    }

  def apply(inner: Route): Route =
    withRequestTimeout(requestTimeout) {
      logRequests {
        handleExceptions(exceptionHandler) {
          handleRejections(rejectionHandler)(inner)
        }
      }
    }

  private def unsafeRun(effect: UIO[Unit]): Unit =
    Unsafe.unsafe(implicit u => runtime.unsafe.run(effect).getOrThrowFiberFailure())
}
