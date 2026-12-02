# tapir-zio-akka-bookstore-seed

[![CI](https://github.com/rechemendia/tapir-zio-akka-bookstore-seed/actions/workflows/ci.yml/badge.svg)](https://github.com/rechemendia/tapir-zio-akka-bookstore-seed/actions/workflows/ci.yml)

Bookstore API seed built with ZIO 2, Akka HTTP, tapir and Akka typed actors. It follows the same domain and layering as [tapir-http4s-seed](https://github.com/rechemendia/tapir-http4s-seed), with ZLayer instead of macwire and Akka HTTP instead of http4s.

- Endpoints described once with tapir; Swagger UI at `/docs`.
- ZIO 2: `ZLayer` wiring, typed errors (`IO[BookError, A]`), `Ref` in-memory repository.
- zio-json codecs, zio-config typed configuration, zio-logging on SLF4J and logback.
- Two Akka typed actors fed through a port: `StatsActor` (counters) and `WebhookActor` (webhook delivery).
- Tests: unit, functional (routes and actors), integration (real server) and a load generator.
- No Docker and no database.

Scala 2.13 only: tapir's Akka HTTP interpreter has no Scala 3 build, and mixing `_3` and `_2.13` artifacts fails at runtime.

## Run

```
sbt run
```

The server listens on port 8080. Use `HTTP_PORT=9000 sbt run` to change it.

| URL | What |
|---|---|
| `http://localhost:8080/docs` | Swagger UI |
| `http://localhost:8080/docs/docs.yaml` | OpenAPI spec |

Swagger may show an `INVALID` badge: the online validator cannot reach `localhost`. The spec is fine.

## Endpoints

| Method | Path | Description | Errors |
|---|---|---|---|
| GET | `/health` | liveness | |
| POST | `/books` | create | 400 validation, 409 duplicated isbn |
| GET | `/books` | list, optional `?title=` filter | |
| GET | `/books/{id}` | get one | 404 |
| PUT | `/books/{id}` | update | 400, 404, 409 |
| DELETE | `/books/{id}` | delete | 404 |
| GET | `/stats` | created, updated and deleted counters | |
| POST | `/webhooks` | register a webhook URL | 400 |
| GET | `/webhooks` | list registered URLs | |

Unexpected failures return 500 with a generic body and no internal details.

## Try it by hand

Terminal 1:

```
sbt run
```

Terminal 2, a receiver that answers 200 and prints every delivery:

```
python3 -u scripts/webhook-listener.py        # port 9100
```

Terminal 3:

```bash
B=localhost:8080; J='Content-Type: application/json'
curl $B/health
curl -XPOST $B/webhooks -H "$J" -d '{"url":"http://127.0.0.1:9100/hook"}'
curl -XPOST $B/books -H "$J" -d '{"title":"DDD","isbn":"123","year":2003}'
curl $B/books
curl "$B/books?title=dd"
curl -XPUT $B/books/<id> -H "$J" -d '{"title":"DDD","isbn":"123","year":2004}'
curl $B/stats
curl -XDELETE $B/books/<id>
```

Terminal 2 prints one `WEBHOOK {"event":"book.created",...}` line per create, update and delete. Delivery failures are logged and never reach the API caller.

## Architecture

```
HTTP service (Akka HTTP + tapir)      Core (ZIO)                    Actor service
HttpServer -> Middleware -> Routes -> BookService -> BookRepository
                                         |
                                         +-> BookEvents (port) -> BookActors -> StatsActor
                                                                              -> WebhookActor -> POST to receivers
```

Diagram and notes in [docs/architecture.md](docs/architecture.md).

```
src/main/scala/com/example
  Main.scala                         composition root (ZIO.provide)
  config/AppConfig.scala             typed config layer
  server/HttpServer.scala            ActorSystem and server binding as scoped layers
  books/domain                       Book, BookError, BookEvent, BookRepository
  books/application/BookService      validation and use cases
  books/infrastructure/http          BookEndpoints (tapir), BookRoutes, Middleware, BookJson
  books/infrastructure/actors        BookActors, StatsActor, WebhookActor
  books/infrastructure/repository    InMemoryBookRepository
```

- `BookRoutes` is the only ZIO to Future bridge (`runtime.unsafe.runToFuture`).
- `Middleware` wraps the whole tapir route: timeout, request log, exception handler and not-found handler.
- Resources with a lifecycle (`ActorSystem`, server binding) are scoped layers with `acquireRelease`.

## Tests

```
sbt checkFormat test     # everything
sbt test-unit            # service against the in-memory repository
sbt test-funct           # routes and actors, no network
sbt test-integ           # boots the real server and a fake webhook receiver
sbt "load-test 5000 64"  # 5000 iterations at 64 concurrent fibers, prints throughput and p50/p95/p99
```

The load test runs in-process, so the numbers include the generator sharing the JVM. Use them to compare runs, not as absolute capacity.

## Notes

- Akka 2.6.20 and Akka HTTP 10.2.10 are the last Apache-licensed versions on Maven Central. Newer Akka needs a Lightbend token.
- IntelliJ: if it fails with `NoClassDefFoundError: shapeless/HList`, run "Reload sbt project". `sbt run` is unaffected.

## License

MIT
