package com.example.books.domain

import java.util.UUID

final case class Book(id: UUID, title: String, isbn: String, year: Int)

final case class NewBook(title: String, isbn: String, year: Int)
