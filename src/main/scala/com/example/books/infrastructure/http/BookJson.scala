package com.example.books.infrastructure.http

import com.example.books.domain.{Book, NewBook}
import java.util.UUID
import zio.json._

final case class ErrorBody(error: String)
final case class HealthResponse(status: String)
final case class StatsResponse(created: Int, updated: Int, deleted: Int)
final case class WebhookRequest(url: String)
final case class WebhookPayload(
    event: String,
    book: Option[Book] = None,
    bookId: Option[UUID] = None
)

object BookJson {
  implicit val bookCodec: JsonCodec[Book] = DeriveJsonCodec.gen[Book]
  implicit val newBookCodec: JsonCodec[NewBook] = DeriveJsonCodec.gen[NewBook]
  implicit val errorBodyCodec: JsonCodec[ErrorBody] = DeriveJsonCodec.gen[ErrorBody]
  implicit val healthCodec: JsonCodec[HealthResponse] = DeriveJsonCodec.gen[HealthResponse]
  implicit val statsCodec: JsonCodec[StatsResponse] = DeriveJsonCodec.gen[StatsResponse]
  implicit val webhookRequestCodec: JsonCodec[WebhookRequest] = DeriveJsonCodec.gen[WebhookRequest]
  implicit val webhookPayloadCodec: JsonCodec[WebhookPayload] = DeriveJsonCodec.gen[WebhookPayload]
}
