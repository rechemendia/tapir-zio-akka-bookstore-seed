package com.example.books.infrastructure.http

import com.example.books.domain.{Book, NewBook}
import java.util.UUID
import sttp.model.StatusCode
import sttp.tapir._
import sttp.tapir.generic.auto._
import sttp.tapir.json.zio._

object BookEndpoints {
  import BookJson._

  private val apiError = statusCode.and(jsonBody[ErrorBody])
  private val bookId = path[UUID]("id")

  private val books = endpoint.in("books").tag("books").errorOut(apiError)
  private val webhooksBase = endpoint.in("webhooks").tag("events")

  val health = endpoint.get
    .in("health")
    .tag("ops")
    .out(jsonBody[HealthResponse])
    .summary("Liveness probe")

  val list = books.get
    .in(query[Option[String]]("title"))
    .out(jsonBody[List[Book]])
    .summary("List books, optionally filtered by title")

  val create = books.post
    .in(jsonBody[NewBook])
    .out(statusCode(StatusCode.Created))
    .out(jsonBody[Book])
    .summary("Create a book")

  val find = books.get
    .in(bookId)
    .out(jsonBody[Book])
    .summary("Get a book by id")

  val update = books.put
    .in(bookId)
    .in(jsonBody[NewBook])
    .out(jsonBody[Book])
    .summary("Replace a book")

  val remove = books.delete
    .in(bookId)
    .out(statusCode(StatusCode.NoContent))
    .summary("Delete a book")

  val stats = endpoint.get
    .in("stats")
    .tag("events")
    .out(jsonBody[StatsResponse])
    .summary("Counters kept by the stats actor")

  val registerWebhook = webhooksBase.post
    .errorOut(apiError)
    .in(jsonBody[WebhookRequest])
    .out(statusCode(StatusCode.Created))
    .out(jsonBody[WebhookRequest])
    .summary("Register a URL that receives every book event")

  val listWebhooks = webhooksBase.get
    .out(jsonBody[List[WebhookRequest]])
    .summary("List registered webhook URLs")
}
