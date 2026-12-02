package com.example.books.infrastructure.repository

import com.example.books.domain._
import java.util.UUID
import zio._

final case class InMemoryBookRepository(store: Ref[Map[UUID, Book]]) extends BookRepository {

  def findAll(title: Option[String]): IO[BookError, List[Book]] =
    store.get.map { books =>
      val all = books.values.toList.sortBy(_.title)
      title.fold(all)(t => all.filter(_.title.toLowerCase.contains(t.toLowerCase)))
    }

  def findById(id: UUID): IO[BookError, Book] =
    store.get.map(_.get(id)).someOrFail(BookError.NotFound(id))

  def create(book: Book): IO[BookError, Book] =
    store
      .modify { books =>
        if (books.values.exists(_.isbn == book.isbn))
          Left(BookError.AlreadyExists(book.isbn)) -> books
        else Right(book) -> books.updated(book.id, book)
      }
      .flatMap(ZIO.fromEither(_))

  def update(book: Book): IO[BookError, Book] =
    store
      .modify { books =>
        if (!books.contains(book.id)) Left(BookError.NotFound(book.id)) -> books
        else if (books.values.exists(b => b.isbn == book.isbn && b.id != book.id))
          Left(BookError.AlreadyExists(book.isbn)) -> books
        else Right(book) -> books.updated(book.id, book)
      }
      .flatMap(ZIO.fromEither(_))

  def delete(id: UUID): IO[BookError, Unit] =
    store
      .modify { books =>
        if (books.contains(id)) Right(()) -> (books - id)
        else Left(BookError.NotFound(id)) -> books
      }
      .flatMap(ZIO.fromEither(_))
}

object InMemoryBookRepository {
  val layer: ULayer[BookRepository] =
    ZLayer.fromZIO(Ref.make(Map.empty[UUID, Book]).map(InMemoryBookRepository(_)))
}
