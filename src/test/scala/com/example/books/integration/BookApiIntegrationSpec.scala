package com.example.books.integration

import akka.actor.ClassicActorSystemProvider
import akka.actor.typed.ActorSystem
import akka.http.scaladsl.Http
import akka.http.scaladsl.model._
import akka.http.scaladsl.server.Directives._
import akka.http.scaladsl.unmarshalling.Unmarshal
import scala.concurrent.{Promise => ScalaPromise}
import zio.json._
import com.example.books.application.BookService
import com.example.books.domain.Book
import com.example.books.infrastructure.actors.BookActors
import com.example.books.infrastructure.http.BookJson._
import com.example.books.infrastructure.http.{BookRoutes, WebhookPayload}
import com.example.books.infrastructure.repository.InMemoryBookRepository
import com.example.config.{AppConfig, HttpConfig}
import com.example.server.HttpServer
import zio._
import zio.test._

object BookApiIntegrationSpec extends ZIOSpecDefault {

  private final case class Client(base: String, system: ActorSystem[Nothing]) {
    private implicit val provider: ClassicActorSystemProvider = system

    def send(method: HttpMethod, path: String, body: String = ""): Task[HttpResponse] =
      ZIO.fromFuture { _ =>
        Http().singleRequest(
          HttpRequest(
            method,
            s"$base$path",
            entity = HttpEntity(ContentTypes.`application/json`, body)
          )
        )
      }

    def as[A: JsonDecoder](response: HttpResponse): Task[A] =
      ZIO
        .fromFuture(implicit ec => Unmarshal(response).to[String])
        .flatMap(text => ZIO.fromEither(text.fromJson[A]).mapError(new RuntimeException(_)))

    def discard(response: HttpResponse): Task[Unit] =
      ZIO.fromFuture(_ => response.discardEntityBytes().future()).unit
  }

  private val client = for {
    binding <- ZIO.service[Http.ServerBinding]
    system <- ZIO.service[ActorSystem[Nothing]]
  } yield Client(s"http://127.0.0.1:${binding.localAddress.getPort}", system)

  private val body = """{"title":"DDD","isbn":"123","year":2003}"""

  def spec: Spec[Any, Any] =
    suite("Book API over a real socket")(
      test("full lifecycle: create, read, update, delete") {
        for {
          c <- client
          created <- c.send(HttpMethods.POST, "/books", body)
          book <- c.as[Book](created)
          fetched <- c.send(HttpMethods.GET, s"/books/${book.id}").flatMap(c.as[Book](_))
          updated <- c
            .send(
              HttpMethods.PUT,
              s"/books/${book.id}",
              """{"title":"New","isbn":"123","year":2004}"""
            )
            .flatMap(c.as[Book](_))
          deleted <- c.send(HttpMethods.DELETE, s"/books/${book.id}")
          _ <- c.discard(deleted)
          gone <- c.send(HttpMethods.GET, s"/books/${book.id}")
          _ <- c.discard(gone)
        } yield assertTrue(
          created.status == StatusCodes.Created,
          fetched == book,
          updated.title == "New",
          deleted.status == StatusCodes.NoContent,
          gone.status == StatusCodes.NotFound
        )
      },
      test("a registered webhook receives the event when a book is created") {
        ZIO.scoped {
          for {
            c <- client
            system <- ZIO.service[ActorSystem[Nothing]]
            received = ScalaPromise[String]()
            receiver <- ZIO.acquireRelease(ZIO.fromFuture { _ =>
              implicit val provider: ClassicActorSystemProvider = system
              Http()
                .newServerAt("127.0.0.1", 0)
                .bind(post(entity(as[String]) { payload =>
                  received.trySuccess(payload)
                  complete(StatusCodes.OK)
                }))
            })(binding => ZIO.fromFuture(_ => binding.unbind()).ignore)
            url = s"http://127.0.0.1:${receiver.localAddress.getPort}/hook"
            registered <- c.send(HttpMethods.POST, "/webhooks", s"""{"url":"$url"}""")
            _ <- c.discard(registered)
            _ <- c.send(HttpMethods.POST, "/books", body).flatMap(c.discard)
            payload <- ZIO
              .fromFuture(_ => received.future)
              .timeoutFail(new RuntimeException("webhook was not delivered"))(5.seconds)
            decoded <- ZIO
              .fromEither(payload.fromJson[WebhookPayload])
              .mapError(new RuntimeException(_))
          } yield assertTrue(
            registered.status == StatusCodes.Created,
            decoded.event == "book.created",
            decoded.book.map(_.title).contains("DDD")
          )
        }
      } @@ TestAspect.withLiveClock,
      test("an unreachable webhook does not break the API") {
        for {
          c <- client
          registered <- c.send(
            HttpMethods.POST,
            "/webhooks",
            """{"url":"http://127.0.0.1:1/dead"}"""
          )
          _ <- c.discard(registered)
          created <- c.send(
            HttpMethods.POST,
            "/books",
            """{"title":"X","isbn":"x-1","year":2001}"""
          )
          _ <- c.discard(created)
        } yield assertTrue(created.status == StatusCodes.Created)
      },
      test("handles many parallel clients without losing writes") {
        for {
          c <- client
          _ <- ZIO
            .foreachParDiscard(1 to 100) { i =>
              c.send(HttpMethods.POST, "/books", s"""{"title":"B$i","isbn":"i-$i","year":2000}""")
                .flatMap(c.discard)
            }
            .withParallelism(16)
          listed <- c.send(HttpMethods.GET, "/books").flatMap(c.as[List[Book]](_))
        } yield assertTrue(listed.size == 100)
      }
    ).provide(
      ZLayer.succeed(AppConfig(HttpConfig("127.0.0.1", 0, 5))),
      InMemoryBookRepository.layer,
      BookService.layer,
      BookActors.layer,
      BookRoutes.layer,
      HttpServer.actorSystemLayer,
      HttpServer.layer
    ) @@ TestAspect.timeout(60.seconds)
}
