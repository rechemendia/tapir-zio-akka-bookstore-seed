package com.example.books.infrastructure.actors

import akka.actor.ClassicActorSystemProvider
import akka.actor.typed.{ActorRef, ActorSystem, Behavior, Scheduler}
import akka.actor.typed.scaladsl.AskPattern._
import akka.http.scaladsl.Http
import akka.http.scaladsl.model._
import akka.util.Timeout
import com.example.books.domain.{BookError, BookEvent, BookEvents}
import com.example.books.infrastructure.http.{BookJson, WebhookPayload}
import java.net.URI
import scala.concurrent.Future
import scala.concurrent.duration.{FiniteDuration, SECONDS}
import scala.util.Try
import zio.json._
import zio._

final case class BookActors(
    system: ActorSystem[Nothing],
    stats: ActorRef[StatsActor.Command],
    webhooks: ActorRef[WebhookActor.Command]
) extends BookEvents {

  private implicit val timeout: Timeout = Timeout(FiniteDuration(3, SECONDS))
  private implicit val scheduler: Scheduler = system.scheduler

  def publish(event: BookEvent): UIO[Unit] =
    ZIO.succeed {
      stats ! StatsActor.Record(event)
      webhooks ! WebhookActor.Notify(event)
    }

  val currentStats: UIO[StatsActor.Stats] =
    ZIO.fromFuture(_ => stats.ask[StatsActor.Stats](replyTo => StatsActor.Get(replyTo))).orDie

  val subscribers: UIO[Set[String]] =
    ZIO
      .fromFuture(_ => webhooks.ask[Set[String]](replyTo => WebhookActor.Subscribers(replyTo)))
      .orDie

  def register(url: String): IO[BookError, Set[String]] =
    ZIO
      .fail(BookError.Validation("url must be an absolute http or https url"))
      .unless(isValid(url)) *>
      ZIO
        .fromFuture(_ => webhooks.ask[Set[String]](replyTo => WebhookActor.Register(url, replyTo)))
        .orDie

  private def isValid(url: String): Boolean =
    Try(new URI(url)).toOption.exists { uri =>
      Option(uri.getScheme).exists(s => s == "http" || s == "https") && Option(
        uri.getHost
      ).isDefined
    }
}

object BookActors {

  private implicit val spawnTimeout: Timeout = Timeout(FiniteDuration(3, SECONDS))

  val layer: ZLayer[ActorSystem[Nothing], Throwable, BookActors] =
    ZLayer.fromZIO(
      for {
        system <- ZIO.service[ActorSystem[Nothing]]
        stats <- spawn(system, StatsActor(), "book-stats")
        webhooks <- spawn(system, WebhookActor(deliver(system)), "book-webhooks")
      } yield BookActors(system, stats, webhooks)
    )

  private def spawn[T](
      system: ActorSystem[Nothing],
      behavior: Behavior[T],
      name: String
  ): Task[ActorRef[T]] =
    ZIO.attempt(system.systemActorOf(behavior, name))

  private def payload(event: BookEvent): String = {
    import BookJson._
    val body = event match {
      case BookEvent.Created(book) => WebhookPayload(event.name, book = Some(book))
      case BookEvent.Updated(book) => WebhookPayload(event.name, book = Some(book))
      case BookEvent.Deleted(id)   => WebhookPayload(event.name, bookId = Some(id))
    }
    body.toJson
  }

  private def deliver(system: ActorSystem[Nothing])(url: String, event: BookEvent): Future[Unit] = {
    implicit val provider: ClassicActorSystemProvider = system
    implicit val ec: scala.concurrent.ExecutionContext = system.executionContext
    Future.unit
      .flatMap { _ =>
        Http().singleRequest(
          HttpRequest(
            HttpMethods.POST,
            url,
            entity = HttpEntity(ContentTypes.`application/json`, payload(event))
          )
        )
      }
      .flatMap { response =>
        response.discardEntityBytes().future().map { _ =>
          if (!response.status.isSuccess()) throw new RuntimeException(s"status ${response.status}")
        }
      }
  }
}
