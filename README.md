# Polyverse

A polyglot experimental platform for distributed economic simulation.

## Purpose

Polyverse explores distributed system architectures, programming languages, and infrastructure through a shared problem domain. Independently simulated worlds produce resources on their own ticks and trade through a common market.

**The architecture is the experiment.**

## Research Areas

- Distributed state ownership and persistence.
- Synchronization of independent state machines.
- Transactional consistency across service boundaries.
- Dynamic workload distribution and worker migration.
- Interchangeable service implementations.
- Behavioral equivalence across programming languages.
- Performance and implementation complexity.

## Architecture

The architecture is organized around independently deployable components.

- **Orchestrator** manages container lifecycles and infrastructure.
- **World** owns the persistent state and simulation rules of each world.
- **Exchange** runs the shared market and settles trades between participants.
- **Workers** drive the execution of simulation ticks.
- **Agents** participate autonomously through the player API.
- **Clients** provide interfaces for players and operators.

Components may have multiple implementations using different languages, frameworks, and architectural approaches. Shared contracts and repeatable scenarios let us compare their behavior under the same conditions.

## Development Principles

- Develop incrementally.
- Make state ownership explicit.
- Use the minimum infrastructure each experiment requires.
- Make behavior observable and reproducible.
- Let practical requirements drive the architecture.

## Implementation

The [Kotlin and Spring Boot world service](services/world-kotlin-spring/) owns state in PostgreSQL. The [Go tick worker](services/tick-worker-go/) calculates grain production from world snapshots received over HTTP. The initial implementation plan uses Go for orchestration and agents, and Rust for the exchange.

See [local development](docs/local-development.md) for setup and verification.

## License

[Apache License 2.0](LICENSE)
