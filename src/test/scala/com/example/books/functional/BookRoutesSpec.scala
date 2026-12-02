package com.example.books.functional

import akka.http.scaladsl.model._
import akka.http.scaladsl.server.Route
import com.example.books.application.BookService
import com.example.books.domain.Book
import com.example.books.infrastructure.actors.BookActors
import com.example.books.infrastructure.http.BookJson._
import com.example.books.infrastructure.http.{BookRoutes, StatsResponse, WebhookRequest}
import com.example.server.HttpServer
import com.example.books.infrastructure.repository.InMemoryBookRepository
import com.example.config.{AppConfig, HttpConfig}
import java.util.UUID
import zio._
import zio.json._
import zio.test._
import zio.test.akkahttp.{RouteTest, RouteTestEnvironment}
import zio.test.akkahttp.assertions._
import akka.actor.ActorSystem
import akka.stream.Materializer

object BookRoutesSpec extends ZIOSpecDefault {

  private def json(body: String) = HttpEntity(ContentTypes.`application/json`, body)

  private val validBody = """{"title":"DDD","isbn":"123","year":2003}"""

  private val routes: ZIO[BookRoutes, Nothing, Route] = ZIO.serviceWith[BookRoutes](_.routes)

  def spec: Spec[Any, Any] =
    suite("BookRoutes")(
      test("GET /health returns 200") {
        routes
          .flatMap(r => Get("/health") ~> r)
          .map(res => assertTrue(res.handled.get.status == StatusCodes.OK))
      },
      test("POST /books creates a book and GET returns it") {
        for {
          r <- routes
          created <- Post("/books", json(validBody)) ~> r
          book = created.handled.get.entityAs[String].toOption.get.fromJson[Book].toOption.get
          fetched <- Get(s"/books/${book.id}") ~> r
          listed <- Get("/books?title=dd") ~> r
        } yield assertTrue(
          created.handled.get.status == StatusCodes.Created,
          fetched.handled.get.status == StatusCodes.OK,
          fetched.handled.get.entityAs[String].toOption.get.fromJson[Book].toOption.get == book,
          listed.handled.get
            .entityAs[String]
            .toOption
            .get
            .fromJson[List[Book]]
            .toOption
            .get == List(book)
        )
      },
      test("GET unknown id returns 404") {
        for {
          r <- routes
          res <- Get(s"/books/${UUID.randomUUID()}") ~> r
        } yield assertTrue(res.handled.get.status == StatusCodes.NotFound)
      },
      test("POST with an empty title returns 400") {
        for {
          r <- routes
          res <- Post("/books", json("""{"title":"","isbn":"1","year":2000}""")) ~> r
        } yield assertTrue(res.handled.get.status == StatusCodes.BadRequest)
      },
      test("POST with malformed JSON returns 400") {
        for {
          r <- routes
          res <- Post("/books", json("""{"title":""")) ~> r
        } yield assertTrue(res.handled.get.status == StatusCodes.BadRequest)
      },
      test("POST with a duplicated isbn returns 409") {
        for {
          r <- routes
          _ <- Post("/books", json(validBody)) ~> r
          res <- Post("/books", json(validBody)) ~> r
        } yield assertTrue(res.handled.get.status == StatusCodes.Conflict)
      },
      test("GET /stats counts the events published by the service") {
        for {
          r <- routes
          created <- Post("/books", json(validBody)) ~> r
          id = created.handled.get.entityAs[String].toOption.get.fromJson[Book].toOption.get.id
          _ <- Delete(s"/books/$id") ~> r
          stats <- Get("/stats") ~> r
        } yield assertTrue(
          stats.handled.get
            .entityAs[String]
            .toOption
            .get
            .fromJson[StatsResponse]
            .toOption
            .get == StatsResponse(1, 0, 1)
        )
      },
      test("POST /webhooks registers a url and rejects invalid ones") {
        for {
          r <- routes
          ok <- Post("/webhooks", json("""{"url":"http://localhost:9999/hook"}""")) ~> r
          bad <- Post("/webhooks", json("""{"url":"ftp://nope"}""")) ~> r
          listed <- Get("/webhooks") ~> r
        } yield assertTrue(
          ok.handled.get.status == StatusCodes.Created,
          bad.handled.get.status == StatusCodes.BadRequest,
          listed.handled.get
            .entityAs[String]
            .toOption
            .get
            .fromJson[List[WebhookRequest]]
            .toOption
            .get ==
            List(WebhookRequest("http://localhost:9999/hook"))
        )
      },
      test("GET /docs/docs.yaml serves the generated OpenAPI") {
        for {
          r <- routes
          res <- Get("/docs/docs.yaml") ~> r
          body = res.handled.get.entityAs[String].toOption.get
        } yield assertTrue(
          res.handled.get.status == StatusCodes.OK,
          body.contains("/books/{id}"),
          body.contains("/webhooks")
        )
      },
      test("PUT updates and DELETE removes a book") {
        for {
          r <- routes
          created <- Post("/books", json(validBody)) ~> r
          id = created.handled.get.entityAs[String].toOption.get.fromJson[Book].toOption.get.id
          updated <- Put(s"/books/$id", json("""{"title":"New","isbn":"123","year":2004}""")) ~> r
          deleted <- Delete(s"/books/$id") ~> r
          gone <- Get(s"/books/$id") ~> r
        } yield assertTrue(
          updated.handled.get
            .entityAs[String]
            .toOption
            .get
            .fromJson[Book]
            .toOption
            .get
            .title == "New",
          deleted.handled.get.status == StatusCodes.NoContent,
          gone.handled.get.status == StatusCodes.NotFound
        )
      }
    ).provideSome[Materializer with RouteTest.Config with ActorSystem](
      ZLayer.succeed(AppConfig(HttpConfig("localhost", 0, 5))),
      InMemoryBookRepository.layer,
      BookService.layer,
      BookActors.layer,
      HttpServer.actorSystemLayer,
      BookRoutes.layer
    ).provideShared(RouteTestEnvironment.environment)
}
