# Lab 5 Modules & Application Events -- Project Report

## EIP diagram (before)

![Before diagram](diagrams/before.png)

[What the starter actually does, as drawn. Not what it should do.]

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

[Files and behaviour, one change per difference. Not a restatement of the starter README.]

## Technical decisions

[Why each change matches the target pattern or module rule (channel kind, router, module dependencies, transactions), and what you rejected.]

## How I verified

[The run against Manual verification in the guide, `./gradlew check` with `@Disabled` removed, which test failed first, what you fixed. You remain accountable for correctness.]

## AI disclosure

Fill **either** the list **or** the no-AI line.

- **Tools / skills:** …
- **Purpose:** …
- **Representative prompts:** … (or appendix)
- **Affected files/sections:** …
- **Validation steps:** …
- **Citations:** … (external snippets you adapted)
- **Human-reviewed:** what you checked, changed, or rejected

Or: **No AI assistance** was used for this lab.
