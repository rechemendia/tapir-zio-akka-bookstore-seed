# tapir-zio-akka-bookstore-seed

Interview demo: tapir endpoints (with Swagger UI) over Akka HTTP, a ZIO 2 service layer, and two typed Akka actors fed by domain events.

## Layout

- `books/domain`: models, `BookError` ADT, `BookRepository` port, `BookEvent` and the `BookEvents` port. No framework imports.
- `books/application`: `BookService` (validation, use cases, publishes events).
- `books/infrastructure/repository`: `Ref`-based in-memory adapter.
- `books/infrastructure/actors`: `BookActors` (the `BookEvents` adapter), `StatsActor` (immutable counters) and `WebhookActor` (immutable subscriber set, delivers over HTTP).
- `books/infrastructure/http`: `BookEndpoints` (tapir descriptions), `BookRoutes` (server logic, ZIO to Future bridge, Swagger at `/docs`), zio-json codecs in `BookJson`, `Middleware`.
- `server/HttpServer.scala`: `ActorSystem` and server binding as scoped layers.
- `Main.scala`: wires every layer with `provide`.

## Commands

`sbt run`, `sbt test`, `sbt test-unit`, `sbt test-funct`, `sbt test-integ`, `sbt "load-test [iterations] [concurrency] [baseUrl]"`, `sbt format`, `sbt checkFormat`.

## Rules

- Dependencies point inward: domain knows nothing of application or infrastructure.
- Every resource with a lifecycle is a `ZLayer.scoped` with `acquireRelease`.
- Domain errors go through the typed error channel; HTTP status mapping lives only in `BookRoutes.handle`.
- Actors hold immutable state and return a new behavior per message; ZIO talks to them with the ask pattern.
- A failing webhook is logged and never breaks the API.
- No mocks: tests use the in-memory layer and a fake webhook receiver.
- Config comes from `application.conf` with env overrides (`HTTP_HOST`, `HTTP_PORT`).
- Scala 2.13 only: `tapir-akka-http-server` has no Scala 3 artifact and fails at runtime when mixed with the `_3` tapir modules.
