package com.example.books.functional

import com.example.books.domain.{Book, BookError, BookEvent}
import com.example.books.infrastructure.actors.{BookActors, StatsActor}
import com.example.server.HttpServer
import java.util.UUID
import zio._
import zio.test._

object BookActorsSpec extends ZIOSpecDefault {

  private val book = Book(UUID.randomUUID(), "DDD", "123", 2003)

  def spec: Spec[Any, Any] =
    suite("BookActors")(
      test("the stats actor folds events into an immutable state") {
        for {
          actors <- ZIO.service[BookActors]
          _ <- actors.publish(BookEvent.Created(book))
          _ <- actors.publish(BookEvent.Created(book))
          _ <- actors.publish(BookEvent.Updated(book))
          _ <- actors.publish(BookEvent.Deleted(book.id))
          stats <- actors.currentStats
        } yield assertTrue(stats == StatsActor.Stats(created = 2, updated = 1, deleted = 1))
      },
      test("registering the same url twice keeps one subscriber") {
        for {
          actors <- ZIO.service[BookActors]
          _ <- actors.register("http://localhost:9/hook")
          _ <- actors.register("http://localhost:9/hook")
          urls <- actors.subscribers
        } yield assertTrue(urls == Set("http://localhost:9/hook"))
      },
      test("registering a non http url is a validation error") {
        for {
          actors <- ZIO.service[BookActors]
          ftp <- actors.register("ftp://host/hook").flip
          junk <- actors.register("not a url").flip
        } yield assertTrue(
          ftp.isInstanceOf[BookError.Validation],
          junk.isInstanceOf[BookError.Validation]
        )
      }
    ).provide(HttpServer.actorSystemLayer, BookActors.layer) @@ TestAspect.timeout(30.seconds)
}
