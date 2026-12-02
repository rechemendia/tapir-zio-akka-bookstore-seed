package com.example.books.infrastructure.actors

import akka.actor.typed.{ActorRef, Behavior}
import akka.actor.typed.scaladsl.Behaviors
import com.example.books.domain.BookEvent

object StatsActor {

  final case class Stats(created: Int, updated: Int, deleted: Int) {
    def record(event: BookEvent): Stats = event match {
      case _: BookEvent.Created => copy(created = created + 1)
      case _: BookEvent.Updated => copy(updated = updated + 1)
      case _: BookEvent.Deleted => copy(deleted = deleted + 1)
    }
  }

  sealed trait Command
  final case class Record(event: BookEvent) extends Command
  final case class Get(replyTo: ActorRef[Stats]) extends Command

  def apply(stats: Stats = Stats(0, 0, 0)): Behavior[Command] =
    Behaviors.receiveMessage {
      case Record(event) => apply(stats.record(event))
      case Get(replyTo) =>
        replyTo ! stats
        Behaviors.same
    }
}
