# Architecture

![Architecture](architecture.svg)

The same view as a text diagram:

```mermaid
flowchart LR
  Client([Client]) -->|HTTP| Server
  subgraph HTTP["HTTP service (Akka HTTP + tapir)"]
    Server[HttpServer] --> MW[Middleware]
    MW --> Routes[BookRoutes + BookEndpoints]
  end
  Routes -->|runToFuture| Service
  subgraph Core["Core (ZIO)"]
    Service[BookService] --> Repo[(BookRepository)]
    Service --> Events[(BookEvents port)]
  end
  Repo -.-> InMem[InMemoryBookRepository]
  Events -.-> Actors
  subgraph ActorSvc["Actor service (typed ActorSystem)"]
    Actors[BookActors] --> Stats[StatsActor]
    Actors --> Hook[WebhookActor]
  end
  Hook -->|POST| Receiver([Webhook receiver])
  Main[Main: ZLayer wiring] -. composes .-> Server
```

- `Main` is the composition root. `ZIO.provide` wires every layer and the compiler checks the graph.
- `BookRoutes` is the only ZIO to Future bridge: `runtime.unsafe.runToFuture` runs a lazy effect and returns a `Future`, which is what tapir and Akka HTTP expect.
- `Middleware` wraps the whole tapir route: timeout, request log, exception handler (generic 500) and not-found handler.
- `BookEvents` is a port. `BookActors` is its adapter, so the core never imports Akka.
- Logs go through zio-logging to SLF4J and logback. There are no metrics.
