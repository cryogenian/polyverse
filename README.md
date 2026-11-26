# Polyverse

Polyverse is an experimental platform for distributed economic simulation. The current demo runs a **Kotlin/Spring Boot service** and **Go workers** that advance independently simulated worlds.

## What runs today

| Component | What to look at |
|---|---|
| [World service](services/world-kotlin-spring/) | Kotlin, Spring Boot and PostgreSQL. Owns world state, assigns tick jobs with expiring leases and commits tick results. |
| [Tick worker](services/tick-worker-go/worker.go) | Go. Claims work over HTTP, renews its lease during processing and retries result submission. [Unit tests](services/tick-worker-go/worker_test.go) cover retries and lease renewal. |
| [Integration test](scripts/test-world-ticks.ps1) | Exercises competing workers, lease expiry and reassignment, duplicate results and persistence after container recreation. |

The demo starts two worlds that advance at different rates. Each worker calculates grain production from a snapshot supplied by the world service. The service owns the database, so workers can be replaced without moving persistent state.

See [local development](docs/local-development.md) for Docker Compose setup, a two-worker demo and the commands to run the integration test.

## Purpose

Polyverse explores distributed system architectures, programming languages, and infrastructure through a shared problem domain. Independently simulated worlds produce resources on their own ticks. A shared market will let them trade.

**The architecture is the experiment.**

## Research Areas

- Distributed state ownership and persistence.
- Synchronization of independent state machines.
- Transactional consistency across service boundaries.
- Dynamic workload distribution and worker migration.
- Interchangeable service implementations.
- Behavioral equivalence across programming languages.
- Performance and implementation complexity.

## Planned Architecture

World services and tick workers are implemented. The other planned components are:

- **Orchestrator** manages container lifecycles and infrastructure.
- **Exchange** runs the shared market and settles trades between participants.
- **Agents** participate autonomously through the player API.
- **Clients** provide interfaces for players and operators.

The initial plan uses Go for orchestration and agents, and Rust for the exchange. Components may have multiple implementations. Shared contracts and repeatable scenarios let us compare their behavior under the same conditions.

## Development Principles

- Develop incrementally.
- Make state ownership explicit.
- Use the minimum infrastructure each experiment requires.
- Make behavior observable and reproducible.
- Let practical requirements drive the architecture.

## License

[Apache License 2.0](LICENSE)
