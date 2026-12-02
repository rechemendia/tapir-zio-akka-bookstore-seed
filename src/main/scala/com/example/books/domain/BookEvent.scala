package com.example.books.domain

import java.util.UUID
import zio._

sealed trait BookEvent extends Product with Serializable {
  def name: String
}

object BookEvent {
  final case class Created(book: Book) extends BookEvent { val name = "book.created" }
  final case class Updated(book: Book) extends BookEvent { val name = "book.updated" }
  final case class Deleted(id: UUID) extends BookEvent { val name = "book.deleted" }
}

trait BookEvents {
  def publish(event: BookEvent): UIO[Unit]
}

object BookEvents {
  val noop: ULayer[BookEvents] =
    ZLayer.succeed(new BookEvents {
      def publish(event: BookEvent): UIO[Unit] = ZIO.unit
    })
}
