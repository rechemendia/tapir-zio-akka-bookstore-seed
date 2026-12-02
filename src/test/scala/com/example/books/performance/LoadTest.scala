package com.example.books.performance

import akka.actor.ClassicActorSystemProvider
import akka.actor.typed.ActorSystem
import akka.actor.typed.scaladsl.Behaviors
import akka.http.scaladsl.Http
import akka.http.scaladsl.model._
import akka.http.scaladsl.unmarshalling.Unmarshal
import com.example.books.application.BookService
import com.example.books.domain.Book
import com.example.books.infrastructure.actors.BookActors
import com.example.books.infrastructure.http.BookJson._
import com.example.books.infrastructure.http.BookRoutes
import com.example.books.infrastructure.repository.InMemoryBookRepository
import com.example.config.{AppConfig, HttpConfig}
import com.example.server.HttpServer
import com.typesafe.config.ConfigFactory
import java.util.concurrent.atomic.AtomicInteger
import zio._
import zio.json._

/** Usage: sbt "load-test [iterations] [concurrency] [baseUrl]" Each iteration is POST /books, GET
  * /books/{id}, GET /health. Without baseUrl the app is started in-process on a random port.
  */
object LoadTest extends ZIOAppDefault {

  override val bootstrap: ZLayer[ZIOAppArgs, Any, Any] = Runtime.removeDefaultLoggers

  private final case class Sample(op: String, nanos: Long, ok: Boolean)

  private val isbnCounter = new AtomicInteger(0)

  private val clientSystem: ZLayer[Any, Throwable, ActorSystem[Nothing]] =
    ZLayer.scoped(
      ZIO.acquireRelease(
        ZIO.attempt(
          ActorSystem[Nothing](
            Behaviors.empty,
            "load-client",
            ConfigFactory.parseString(
              """akka.http.host-connection-pool {
                |  max-connections = 256
                |  max-open-requests = 4096
                |  min-connections = 64
                |}""".stripMargin
            )
          )
        )
      )(system => ZIO.fromFuture { _ => system.terminate(); system.whenTerminated }.ignore)
    )

  private def timed[A](op: String)(
      effect: ZIO[ActorSystem[Nothing], Throwable, (HttpResponse, A)]
  ): ZIO[ActorSystem[Nothing], Nothing, (Sample, Option[A])] =
    for {
      start <- Clock.nanoTime
      result <- effect.either
      nanos <- Clock.nanoTime.map(_ - start)
    } yield result match {
      case Right((response, value)) => (Sample(op, nanos, response.status.isSuccess()), Some(value))
      case Left(_)                  => (Sample(op, nanos, ok = false), None)
    }

  private def call(request: HttpRequest) =
    ZIO.serviceWithZIO[ActorSystem[Nothing]] { system =>
      implicit val provider: ClassicActorSystemProvider = system
      ZIO.fromFuture(_ => Http().singleRequest(request))
    }

  private def discard(response: HttpResponse) =
    ZIO.serviceWithZIO[ActorSystem[Nothing]] { system =>
      implicit val provider: ClassicActorSystemProvider = system
      ZIO.fromFuture(_ => response.discardEntityBytes().future()).as(response -> ())
    }

  private def iteration(base: String): ZIO[ActorSystem[Nothing], Nothing, List[Sample]] = {
    val isbn = s"load-${isbnCounter.incrementAndGet()}"
    val createRequest = HttpRequest(
      HttpMethods.POST,
      s"$base/books",
      entity = HttpEntity(
        ContentTypes.`application/json`,
        s"""{"title":"Load $isbn","isbn":"$isbn","year":2000}"""
      )
    )
    for {
      created <- timed("POST /books")(
        call(createRequest).flatMap(r =>
          ZIO.serviceWithZIO[ActorSystem[Nothing]] { system =>
            implicit val provider: ClassicActorSystemProvider = system
            ZIO
              .fromFuture(implicit ec => Unmarshal(r).to[String])
              .flatMap(text =>
                ZIO.fromEither(text.fromJson[Book]).mapError(new RuntimeException(_))
              )
              .map(r -> _)
          }
        )
      )
      fetched <- timed("GET /books/{id}")(
        call(HttpRequest(uri = s"$base/books/${created._2.map(_.id).getOrElse("missing")}"))
          .flatMap(discard)
      )
      health <- timed("GET /health")(call(HttpRequest(uri = s"$base/health")).flatMap(discard))
    } yield List(created._1, fetched._1, health._1)
  }

  private def percentile(sorted: Vector[Long], p: Double): Double =
    if (sorted.isEmpty) 0.0
    else sorted(math.min(sorted.size - 1, math.ceil(p * sorted.size).toInt - 1).max(0)) / 1e6

  private def report(samples: List[Sample], wallNanos: Long, concurrency: Int): UIO[Unit] = {
    val line = (name: String, group: List[Sample]) => {
      val sorted = group.map(_.nanos).sorted.toVector
      f"$name%-16s ${group.size}%8d ${group.count(!_.ok)}%6d " +
        f"${percentile(sorted, 0.50)}%8.2f ${percentile(sorted, 0.95)}%8.2f " +
        f"${percentile(sorted, 0.99)}%8.2f ${sorted.lastOption.getOrElse(0L) / 1e6}%8.2f"
    }
    val rps = samples.size / (wallNanos / 1e9)
    Console
      .printLine(
        List(
          f"%nconcurrency=$concurrency requests=${samples.size} wall=${wallNanos / 1e9}%.2fs throughput=$rps%.0f req/s",
          f"${"operation"}%-16s ${"count"}%8s ${"errors"}%6s ${"p50 ms"}%8s ${"p95 ms"}%8s ${"p99 ms"}%8s ${"max ms"}%8s"
        ) ++ samples.groupBy(_.op).toList.sortBy(_._1).map { case (op, g) => line(op, g) } :+
          line("ALL", samples)
          mkString "\n"
      )
      .orDie
  }

  private def scenario(
      base: String,
      iterations: Int,
      concurrency: Int
  ): ZIO[ActorSystem[Nothing], Nothing, Unit] =
    for {
      _ <- Console.printLine(s"Warming up (${iterations / 10} iterations)...").orDie
      _ <- ZIO
        .foreachParDiscard(1 to (iterations / 10).max(50))(_ => iteration(base))
        .withParallelism(concurrency)
      start <- Clock.nanoTime
      results <- ZIO
        .foreachPar(1 to iterations)(_ => iteration(base))
        .withParallelism(concurrency)
      wall <- Clock.nanoTime.map(_ - start)
      _ <- report(results.flatten.toList, wall, concurrency)
    } yield ()

  def run: ZIO[ZIOAppArgs, Any, Unit] =
    for {
      args <- getArgs
      iterations = args.lift(0).flatMap(_.toIntOption).getOrElse(5000)
      concurrency = args.lift(1).flatMap(_.toIntOption).getOrElse(64)
      external = args.lift(2)
      _ <- external match {
        case Some(url) => scenario(url, iterations, concurrency).provide(clientSystem)
        case None =>
          ZIO
            .serviceWithZIO[Http.ServerBinding] { binding =>
              scenario(s"http://127.0.0.1:${binding.localAddress.getPort}", iterations, concurrency)
            }
            .provide(
              ZLayer.succeed(AppConfig(HttpConfig("127.0.0.1", 0, 30))),
              InMemoryBookRepository.layer,
              BookService.layer,
              BookActors.layer,
              BookRoutes.layer,
              clientSystem,
              HttpServer.layer
            )
      }
    } yield ()
}
