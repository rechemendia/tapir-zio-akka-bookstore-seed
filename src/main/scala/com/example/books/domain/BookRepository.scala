package com.example.books.domain

import java.util.UUID
import zio.IO

trait BookRepository {
  def findAll(title: Option[String]): IO[BookError, List[Book]]
  def findById(id: UUID): IO[BookError, Book]
  def create(book: Book): IO[BookError, Book]
  def update(book: Book): IO[BookError, Book]
  def delete(id: UUID): IO[BookError, Unit]
}
