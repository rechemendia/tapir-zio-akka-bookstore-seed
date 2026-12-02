package com.example.books.application

import com.example.books.domain._
import java.time.Year
import java.util.UUID
import zio._

trait BookService {
  def list(title: Option[String]): IO[BookError, List[Book]]
  def get(id: UUID): IO[BookError, Book]
  def create(newBook: NewBook): IO[BookError, Book]
  def update(id: UUID, newBook: NewBook): IO[BookError, Book]
  def delete(id: UUID): IO[BookError, Unit]
}

final case class BookServiceLive(repository: BookRepository, events: BookEvents)
    extends BookService {

  def list(title: Option[String]): IO[BookError, List[Book]] =
    repository.findAll(title)

  def get(id: UUID): IO[BookError, Book] =
    ZIO.logAnnotate("bookId", id.toString)(repository.findById(id))

  def create(newBook: NewBook): IO[BookError, Book] =
    for {
      valid <- BookService.validate(newBook)
      id <- Random.nextUUID
      book <- ZIO.logAnnotate("bookId", id.toString)(
        repository.create(Book(id, valid.title, valid.isbn, valid.year)) <*
          ZIO.logInfo("Book created")
      )
      _ <- events.publish(BookEvent.Created(book))
    } yield book

  def update(id: UUID, newBook: NewBook): IO[BookError, Book] =
    ZIO.logAnnotate("bookId", id.toString) {
      for {
        valid <- BookService.validate(newBook)
        book <- repository.update(Book(id, valid.title, valid.isbn, valid.year))
        _ <- ZIO.logInfo("Book updated")
        _ <- events.publish(BookEvent.Updated(book))
      } yield book
    }

  def delete(id: UUID): IO[BookError, Unit] =
    ZIO.logAnnotate("bookId", id.toString)(
      repository.delete(id) *> ZIO.logInfo("Book deleted") *> events.publish(BookEvent.Deleted(id))
    )
}

object BookService {
  val layer: URLayer[BookRepository with BookEvents, BookService] =
    ZLayer.fromFunction(BookServiceLive.apply _)

  private val firstPrintedBookYear = 1450

  private[application] def validate(newBook: NewBook): IO[BookError, NewBook] = {
    val maxYear = Year.now().getValue + 1
    val errors = List(
      Option.when(newBook.title.trim.isEmpty)("title must not be empty"),
      Option.when(newBook.isbn.trim.isEmpty)("isbn must not be empty"),
      Option.when(newBook.year < firstPrintedBookYear || newBook.year > maxYear)(
        s"year must be between $firstPrintedBookYear and $maxYear"
      )
    ).flatten
    ZIO.cond(
      errors.isEmpty,
      newBook.copy(title = newBook.title.trim, isbn = newBook.isbn.trim),
      BookError.Validation(errors.mkString(", "))
    )
  }
}
