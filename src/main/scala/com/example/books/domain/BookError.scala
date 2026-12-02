package com.example.books.domain

import java.util.UUID

sealed trait BookError extends Product with Serializable {
  def message: String
}

object BookError {
  final case class NotFound(id: UUID) extends BookError {
    val message = s"Book $id not found"
  }
  final case class Validation(message: String) extends BookError
  final case class AlreadyExists(isbn: String) extends BookError {
    val message = s"A book with isbn $isbn already exists"
  }
}
