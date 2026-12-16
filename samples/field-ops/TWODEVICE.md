# Two devices, one shelf

The scarce-stock cases from `CORE.md` ("Scarce stock and clocks"), shown live. Two people, Asha and Ravi, each
have a phone. Butter 500 g has 3 on the shelf. Both go offline and both take the last units.

Rules the demo shows (they are the core's rules, not the demo's):

- A removal is a fact. It happened, so every one is accepted and the shelf may go negative.
- A negative shelf opens a recount task. It is work for a person, not an error.
- A count is an observation. A reservation is an intent, and only the server decides it, in arrival order.
- The phone clock never decides. A count stamped with a clock hours off is kept, marked Needs review, and not
  used as the latest count.

## 1. On the phone, no laptop needed

Demo controls (the slider icon on Today) then **Play: two people, last units**. Three stories, as chips:

| Chip | What you see |
|---|---|
| Last units | Both remove 2 offline. Ravi syncs, shelf 1. Asha syncs hours later, shelf -1. A recount opens and lands in Today. |
| Reserve the last 2 | Asha asks first, Ravi reaches the server first. Ravi is confirmed. Asha gets "Only 1 left, not confirmed". |
| Wrong phone clock | Ravi's clock is 3 h fast. His count is marked Needs review and the shelf keeps Asha's count. |

**Next** moves one step, **Auto-play** walks the whole story, **Start over** builds a fresh server and phones.
The line at the bottom explains each step in one sentence.

It is not an animation. Each step calls the real `StockDesk` on a phone and the real `FakeStoreServer`, and every
number on screen is read back from them (`core/.../scenario/ScenarioPlayer.kt`, tests in `ScenarioPlayerTest`).
The story has its own server, so it never disturbs your real task list. Only the recount task is added to the
real Today list, once.

## 2. With a laptop (bonus)

```
scripts/server.sh              # fake store server on http://localhost:8080 (emulator: 10.0.2.2:8080)
```

In the app: Demo controls, **Sync with laptop server** (off by default). The phone then pulls tasks and pushes
changes over HTTP. Turn it off to go back to the built-in server. Switching clears the phone's local copy and
fills it again from the other server, so the app refuses to switch while changes are still waiting to be sent.

Ravi, the second device, is a command line client on the laptop that uses the same core engine:

```
scripts/ravi.sh offline              # Ravi loses signal
scripts/ravi.sh remove butter 2      # saved on the laptop first, not sent
scripts/ravi.sh online
scripts/ravi.sh sync                 # sends it
scripts/ravi.sh status               # what waits here and what the server says
scripts/ravi.sh clock +3h            # a wrong clock; then: count butter 4, sync
```

The live version of "last units": start the server, open Demo controls, switch on **Sync with laptop server**, then
turn **Offline** on. Tap **Asha removes 2 butter** (saved on the phone, not sent). On the laptop run
`ravi.sh remove butter 2` then `ravi.sh sync`: Ravi is accepted and the shelf shows 1. Turn Offline off on the
phone: Asha's removal is sent, the server accepts it, the shelf goes to -1, and a task "Recount butter 500 g, system
shows -1" lands in Today. `ravi.sh status` shows the same from the laptop. Ravi's queue is the file
`.ravi/state.json`; `ravi.sh forget` clears it; `POST /v1/admin/reset` puts the shelf back to 3.

Endpoints (`remote/.../WireCodec.kt` has the JSON):

| Call | Does |
|---|---|
| `POST /v1/ops` | Task ops, the same batch the phone's outbox sends. |
| `GET /v1/changes?cursor=&limit=` | The change feed. |
| `POST /v1/stock/reserve` | Stock ops: removals, counts and reservations. |
| `GET /v1/stock/status?sku=` | Shelf, held, recounts, review queue (for `ravi.sh status`). |
| `GET /health`, `POST /v1/admin/reset` | Up check, and back to 3 on the shelf. |

## Limits

- The server is the same in-memory fake as in the app. No login, no storage, restart and it forgets.
- Plain HTTP, only to `10.0.2.2` and `localhost` (`network_security_config.xml`). A real phone on wifi would need
  `adb reverse tcp:8080 tcp:8080` and a base URL of `http://localhost:8080`; the app has no field for it yet.
- The scenario phones show what they believe from their last sync, so a phone that stays offline shows an old
  number. That is the point of the story, not a bug.
- The scenario clock is virtual (10:00 start). It never reads the real clock.
- Hand-written JSON codec, no schema, no versioning. Fine for a demo contract, not for a product.
- Ravi's saved state is a plain file with no locking: one command at a time.
- Stock ops are not yet in the Room outbox on the phone. Asha's removal waits in memory, so closing the app loses
  it. The app's real shelf count still goes through the task outbox.
