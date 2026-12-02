package com.example.books.unit

import com.example.books.application.{BookService, BookServiceLive}
import com.example.books.domain._
import com.example.books.infrastructure.repository.InMemoryBookRepository
import java.util.UUID
import zio._
import zio.test._

object BookServiceSpec extends ZIOSpecDefault {

  private val ddd = NewBook("Domain-Driven Design", "978-0321125217", 2003)

  private val service = ZIO.service[BookService]

  def spec: Spec[Any, Any] =
    suite("BookService")(
      test("creates a book and finds it by id") {
        for {
          s <- service
          created <- s.create(ddd)
          found <- s.get(created.id)
        } yield assertTrue(found == created, created.title == ddd.title)
      },
      test("rejects invalid books with every violation") {
        for {
          s <- service
          error <- s.create(NewBook(" ", "", 1000)).flip
        } yield assertTrue(
          error == BookError.Validation(
            error.message
          ),
          error.message.contains("title"),
          error.message.contains("isbn"),
          error.message.contains("year")
        )
      },
      test("rejects a duplicated isbn") {
        for {
          s <- service
          _ <- s.create(ddd)
          error <- s.create(ddd.copy(title = "Other")).flip
        } yield assertTrue(error == BookError.AlreadyExists(ddd.isbn))
      },
      test("filters by title ignoring case") {
        for {
          s <- service
          _ <- s.create(ddd)
          _ <- s.create(NewBook("Scala in Depth", "978-1935182702", 2012))
          result <- s.list(Some("domain"))
        } yield assertTrue(result.map(_.title) == List(ddd.title))
      },
      test("updates an existing book") {
        for {
          s <- service
          created <- s.create(ddd)
          updated <- s.update(created.id, ddd.copy(title = "DDD"))
          found <- s.get(created.id)
        } yield assertTrue(updated.title == "DDD", found == updated)
      },
      test("fails with NotFound on unknown ids") {
        for {
          s <- service
          id <- Random.nextUUID
          getError <- s.get(id).flip
          deleteError <- s.delete(id).flip
        } yield assertTrue(
          getError == BookError.NotFound(id),
          deleteError == BookError.NotFound(id)
        )
      },
      test("every valid book can be created and fetched (property)") {
        check(
          Gen.alphaNumericStringBounded(1, 40),
          Gen.uuid.map(_.toString),
          Gen.int(1450, 2025)
        ) { (title, isbn, year) =>
          for {
            s <- service
            created <- s.create(NewBook(title, isbn, year))
            found <- s.get(created.id)
          } yield assertTrue(found == created)
        }
      },
      test("a blank title is always rejected (property)") {
        check(Gen.listOf(Gen.elements(' ', '\t')).map(_.mkString)) { blank =>
          for {
            s <- service
            error <- s.create(ddd.copy(title = blank)).flip
          } yield assertTrue(error.isInstanceOf[BookError.Validation])
        }
      },
      test("concurrent creates with the same isbn: exactly one wins") {
        for {
          s <- service
          results <- ZIO.foreachPar(1 to 100)(_ => s.create(ddd).either)
        } yield assertTrue(
          results.count(_.isRight) == 1,
          results.count(_ == Left(BookError.AlreadyExists(ddd.isbn))) == 99
        )
      },
      test("concurrent creates with distinct isbns keep every book") {
        for {
          s <- service
          _ <- ZIO.foreachParDiscard(1 to 200)(i => s.create(ddd.copy(isbn = s"isbn-$i")))
          all <- s.list(None)
        } yield assertTrue(all.size == 200)
      },
      test("publishes one event per change") {
        for {
          log <- Ref.make(List.empty[BookEvent])
          events = new BookEvents {
            def publish(event: BookEvent): UIO[Unit] = log.update(_ :+ event)
          }
          repository <- ZIO.service[BookRepository]
          s = BookServiceLive(repository, events)
          book <- s.create(ddd)
          _ <- s.update(book.id, ddd.copy(year = 2004))
          _ <- s.delete(book.id)
          seen <- log.get
        } yield assertTrue(seen.map(_.name) == List("book.created", "book.updated", "book.deleted"))
      },
      test("deletes a book") {
        for {
          s <- service
          created <- s.create(ddd)
          _ <- s.delete(created.id)
          error <- s.get(created.id).flip
        } yield assertTrue(error == BookError.NotFound(created.id))
      }
    ).provide(BookService.layer, InMemoryBookRepository.layer, BookEvents.noop) @@ TestAspect
      .timeout(30.seconds)
}
