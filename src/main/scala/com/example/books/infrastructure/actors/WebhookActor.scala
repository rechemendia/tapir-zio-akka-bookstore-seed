package com.example.books.infrastructure.actors

import akka.actor.typed.{ActorRef, Behavior}
import akka.actor.typed.scaladsl.Behaviors
import com.example.books.domain.BookEvent
import scala.concurrent.Future
import scala.util.{Failure, Success, Try}

object WebhookActor {

  sealed trait Command
  final case class Register(url: String, replyTo: ActorRef[Set[String]]) extends Command
  final case class Subscribers(replyTo: ActorRef[Set[String]]) extends Command
  final case class Notify(event: BookEvent) extends Command
  private final case class Delivered(url: String, result: Try[Unit]) extends Command

  def apply(deliver: (String, BookEvent) => Future[Unit]): Behavior[Command] =
    active(Set.empty, deliver)

  private def active(
      subscribers: Set[String],
      deliver: (String, BookEvent) => Future[Unit]
  ): Behavior[Command] =
    Behaviors.receive { (context, message) =>
      message match {
        case Register(url, replyTo) =>
          val next = subscribers + url
          replyTo ! next
          active(next, deliver)
        case Subscribers(replyTo) =>
          replyTo ! subscribers
          Behaviors.same
        case Notify(event) =>
          subscribers.foreach(url => context.pipeToSelf(deliver(url, event))(Delivered(url, _)))
          Behaviors.same
        case Delivered(url, Success(_)) =>
          context.log.debug("Webhook delivered to {}", url)
          Behaviors.same
        case Delivered(url, Failure(error)) =>
          context.log.warn("Webhook delivery to {} failed: {}", url, error.getMessage)
          Behaviors.same
      }
    }
}
