# Lab 5 Modules & Application Events -- Project Report

## EIP diagram (before)

![Before diagram](diagrams/before.png)

The source file is `diagrams/before.drawio`. The diagram shows what the starter does when it runs (`./gradlew bootRun`), not what it should do:

- **numbers**: the counter publisher is `@Scheduled` and `@Transactional`. The negative publisher is `@Scheduled` but **not** `@Transactional`, so its events are published but the `@ApplicationModuleListener` never receives them. In the log, every `🚀` line has no `📨 Event received` line after it.
- **routing**: the listener sends each event to the `SendNumber` gateway and then to `numberChannel` (direct). The router decides that a number is odd by trying to create an `OddNumberData`, a class of the `odd` module. `evenChannel` is declared publish-subscribe. `oddChannel` is not declared, so Spring creates it as a direct channel.
- **even**: translator (`NumberData → EvenNumberData`) and handler. This part works.
- **odd**: `oddChannel` has two subscribers, the odd flow and `SomeService`. Because the channel is direct, they take turns: 1, 5, 9… go to the odd flow and 3, 7, 11… go to `SomeService`. The odd flow starts with a filter that uses `Parity.isEven`, so it rejects every odd number (`REJECT` and a `MessageFilter` warning in the log). The odd translator and the odd handler never run. A discard flow listens on `discardChannel`, but the filter does not send anything to it.
- **Module dependencies** (red dashed arrows): `odd` uses `routing.internal.Parity`, an internal type of another module, and `routing` uses `odd.OddNumberData`. This makes a cycle `odd → routing → odd`. `ModularityTests` (`verify()`) reports both problems.

## What I specified

I wrote this section after drawing `diagrams/before.png` and running `verify()`, before I changed any code.

### How numbers must flow

- **Counter numbers** (every 100 ms) and **negative numbers** (every 1 s) are both published as a `NumberData` application event inside a transaction. The `@ApplicationModuleListener` receives every one of them and sends it to the `SendNumber` gateway, then to `numberChannel`.
- The **router** looks only at the number. If it is even, it goes to `evenChannel`. If it is odd, it goes to `oddChannel`. This must work for negative numbers too: in Kotlin `-3 % 2` is `-1`, so the check must be `n % 2 == 0`, never `n % 2 == 1`.
- **Even numbers** go through a point-to-point (direct) `evenChannel` to the even translator (`NumberData → EvenNumberData`) and then to the even handler. Nothing else receives them.
- **Odd numbers** go through a publish-subscribe `oddChannel`, so **both** subscribers get every odd number: the odd translator (`NumberData → OddNumberData`) with the odd handler, and `SomeService`.
- No number is rejected, filtered or lost.

### Which module may depend on which

- `numbers` depends on no other module.
- `routing` may use only `NumberData`, the public API of `numbers`. It can use its own `routing.internal` package.
- `even` and `odd` may use only `NumberData`. They are connected to `routing` by channel names, not by code.
- No module may use another module's `internal` package, and there must be no cycles.

### Differences between my diagram and `docs/EIP.png`

| # | Starter (my diagram) | Target | How I will know it is fixed |
|---|---|---|---|
| 1 | The negative publisher has no `@Transactional`, so its events never reach the listener. | Both publishers are `@Transactional`. | Every `🚀` number gets an `📨 Event received` line. The test *negative numbers published on a schedule reach the listener* passes. |
| 2 | `evenChannel` is publish-subscribe. | `evenChannel` is direct (point-to-point). | The test *the even channel is point-to-point* passes. |
| 3 | `oddChannel` is not declared, so Spring creates a direct channel. The odd flow and `SomeService` take turns: each one gets only half of the odd numbers. | `oddChannel` is publish-subscribe, declared in `routing`. | Every odd number logs both `Odd Handler` and `Service Activator`. The tests *the odd channel is publish-subscribe* and *every odd number from the poller reaches both odd consumers* pass. |
| 4 | The odd flow has a filter that uses `Parity.isEven`, so it rejects every odd number. It also uses `routing.internal.Parity`, an internal type of another module. | There is no filter. | No `REJECT` and no `MessageFilter` warning in the log. `Odd Handler: Processed` appears. `verify()` no longer reports the internal type. |
| 5 | The router decides by trying to create `OddNumberData`, a class of the `odd` module. This makes a cycle: `odd → routing → odd`. | The router decides using only `NumberData`. | `verify()` reports no cycle. Even and odd numbers, negative ones included, go to the right channel. |
| 6 | There is a `discardChannel` with a discard handler, but nothing sends messages to it. | It does not exist. | The flows in the code match the target diagram. |

## What I changed

One commit per change, in this order:

| # | Difference | File | Change | New behaviour |
|---|---|---|---|---|
| 1 | Negative events lost | `numbers/NumberSources.kt` | Added `@Transactional` to `publishNegative()`. | Every negative number reaches the listener and the router. |
| 2 | `evenChannel` publish-subscribe | `routing/RoutingFlows.kt` | `evenChannel()` now returns `MessageChannels.direct()`. | `evenChannel` is point-to-point. |
| 3 | `oddChannel` direct (not declared) | `routing/RoutingFlows.kt` | Added the bean `oddChannel()` with `MessageChannels.publishSubscribe()`. | The odd flow and `SomeService` both receive every odd number. |
| 4 | Odd filter | `odd/OddFlows.kt` | Removed the `filter { … }` step and the import of `routing.internal.Parity`. | Odd numbers go straight to the odd translator and the odd handler. No message is rejected. |
| 5 | Router uses `OddNumberData` | `routing/RoutingFlows.kt` | The router now uses `Parity.isEven(m.data)` from its own `routing.internal` package. Removed the import of `odd.OddNumberData`. | `routing` depends only on `NumberData`. The cycle is gone. |
| 6 | Unused discard flow | `odd/OddFlows.kt` | Removed the `discarded()` flow on `discardChannel`. | The flows match the target diagram. |

I also removed `@Disabled` (and its import) from `IntegrationFlowTests` and `ModularityTests`. I did not change anything else in the tests or in the log messages.

## Technical decisions

- **`@Transactional` on the negative publisher.** `@ApplicationModuleListener` is a transactional event listener: it runs only after the publishing transaction commits, asynchronously and in a new transaction. An event published without a transaction is silently dropped. With `@Transactional`, the event is delivered after commit, and the event publication registry (H2) records it and marks it as completed. *Rejected:* changing the listener to a plain `@EventListener`. That would hide the problem, lose the asynchronous delivery and the registry, and the target diagram keeps `@ApplicationModuleListener`.
- **`evenChannel` is direct.** Each even number must be handled once, by the even flow only. That is a Point-to-Point Channel. *Rejected:* deleting the bean and letting Spring create a `DirectChannel` by default. It works, but declaring it with `MessageChannels.direct()` makes the channel kind explicit, as in the diagram.
- **`oddChannel` is publish-subscribe, declared in `routing`.** Both odd consumers must get every odd number. That is a Publish-Subscribe Channel. A direct channel with two subscribers sends each message to only one of them (round-robin), which caused the "half of the numbers" bug. I declared it in `routing` because the target diagram draws it there, next to the router that writes to it. The `odd` module only knows the channel name.
- **No filter in the odd flow.** The router already sends only odd numbers to `oddChannel`, so a filter adds nothing. The filter also used an internal type of another module. *Rejected:* fixing the condition (for example `!Parity.isEven(n)` or `n % 2 != 0` in `odd`). The filter would still be useless, and the target has no filter.
- **The router uses `routing.internal.Parity`.** The routing decision belongs to `routing`. A module may use its own internal packages. Only other modules may not. `Parity.isEven` is `n % 2 == 0`, which is correct for negative numbers: in Kotlin `-3 % 2` is `-1`, so a check like `n % 2 == 1` would send negative odd numbers to `evenChannel`, and `EvenNumberData` would throw. *Rejected:* making `Parity` public (no other module needs it), deleting it and writing `% 2` in the router (it would duplicate the rule), and keeping `OddNumberData` (it made the cycle and used an exception to decide the route).
- **Removed the discard flow.** Without a filter, nothing can send messages to `discardChannel`, so it was dead code. The target does not have it.

## How I verified

1. **Starter.** I ran `./gradlew bootRun` and read the log against the code: the negative numbers had no `📨 Event received` line, odd numbers alternated between `REJECT` in the filter and the service activator, and the odd handler never ran. Then I removed `@Disabled` from `ModularityTests` for a moment and ran `./gradlew test --tests '*ModularityTests*'`. This was the **first test that failed**: `verify()` reported the cycle `odd → routing → odd` and that `odd` used the non-exposed type `soa.routing.internal.Parity`. I put `@Disabled` back until the code was fixed.
2. **After each change** I ran `./gradlew bootRun` and checked the log:
   - change 1: every `🚀` negative number got its `📨 Event received` line;
   - changes 2 and 3: each odd number reached both the filter and the service activator (no more turns);
   - changes 4 and 6: odd numbers logged `Odd Transformer`, `Odd Handler` and `Service Activator`, with no `REJECT` and no warning;
   - change 5: the first version did not compile, because the `val channel = …` line and the `logger.info(…)` line ended up on the same line. After I fixed it, a negative odd number (`-43`) was routed to `oddChannel` and reached both odd consumers.
3. **Manual verification** (from the guide), on the final code:
   1. Every number, from the counter and from the negative publisher, has an `📨 Event received` line and a `🔀 Router` line.
   2. Even numbers, negative ones included, reach only `Even Handler`.
   3. Odd numbers, negative ones included, reach both `Odd Handler` and `Service Activator`.
   4. No `REJECT`, no `MessageFilter` warning, no exception in the log.
   5. `ModularityTests` passes.
4. **Tests.** With `@Disabled` removed from both test classes, I ran `./gradlew ktlintFormat` (it removed trailing spaces in `RoutingFlows.kt`) and `./gradlew check`: **BUILD SUCCESSFUL**, `IntegrationFlowTests` 8/8 and `ModularityTests` 2/2, none skipped. `ModularityTests` also writes the module diagram to `build/spring-modulith-docs/components.puml`.

The tests cannot prove that no message is lost. For that, the evidence is the log of the run.

## AI disclosure

- **Tools / skills:** Claude Code (model Claude Opus 5.5) in VS Code, as an agent with access to this repository. No `AGENTS.md`, `CLAUDE.md` or project skill was used.

- **Purpose:**
  - Explain the lab documents and help me understand the main Spring Modulith and Spring Integration concepts, such as `@ApplicationModuleListener`, transactions, and direct vs publish-subscribe channels.
  - Help me understand the application log and the modularity violations reported by the project.
  - Help with some doubts while I was drawing `diagrams/before.png` in draw.io and review the diagram I created. The agent did not create the diagram.
  - Review the code changes I made in `src/main/kotlin/soa/` and help me check whether they matched the expected behaviour. I made the code changes myself.
  - Help me improve the wording and clarity of some parts of `REPORT.md`.

- **Representative prompts** (translated from Spanish):
  - "Read the files under `src` in this project and explain what each part does."
  - "I have some doubts about `@ApplicationModuleListener`, transactions and the different channel types. Explain them to me."
  - "Review the diagram I drew and tell me if it matches what the starter actually does."
  - "I found this difference between my diagram and the target. Help me understand why it happens."
  - "Review this code change I made and tell me if it is correct and why."
  - "Review this section of my report and tell me what I can correct to make it clearer and simpler."

- **Affected files/sections:**
  - `diagrams/before.png`: AI assistance was limited to answering questions and reviewing the diagram I drew.
  - `src/main/kotlin/soa/`: AI assistance was used to review and validate code changes that I made myself.
  - `REPORT.md`: AI assistance was used to improve wording, clarity and simple English in several sections.

- **Validation steps:**
  - I ran `./gradlew bootRun` and reviewed the application log after my changes to check that the number flow matched the target behaviour.
  - I ran the project tests with `./gradlew test`.
  - I ran `./gradlew ktlintFormat` and `./gradlew ktlintCheck`.
  - I ran `./gradlew check` and confirmed that the build finished successfully with the disabled tests removed.
  - I checked that `ModularityTests` passed and that no module dependency violations remained.
  - During validation, I corrected the routing code after one version did not compile, removed trailing spaces with `ktlintFormat`, and checked that the final module dependencies and message flow matched the target.

- **Citations:** none. No external code snippets or external sources were adapted. The implementation and report were based on the lab guide and the starter project.

- **Human-reviewed:**
  - I drew `diagrams/before.png` myself and decided its final structure after reviewing the starter code and the agent's feedback.
  - I made the changes in `src/main/kotlin/soa/` myself and reviewed the reason for each change.
  - I checked the application behaviour and test results myself before keeping the final changes.
  - I reviewed the AI suggestions for `REPORT.md` and edited the wording before including it in the final report.
