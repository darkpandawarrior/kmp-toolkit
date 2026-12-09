# 3 minute walkthrough

Phone first. Say what you tap, say the plain sentence, name the point it proves. Use a freshly started app
(it starts online and pulls 8 seeded tasks). On the emulator the camera shows a virtual room, so the scan
uses "Try a sample label". On a real phone you can point the camera at a printed shelf label instead.

## 0:00 Today (the phone is the source of truth)
Tap nothing. Point at the hero: progress, the overdue count and one suggested next task.
Say: "Everything here is read from the phone's database. The server is not in this loop."
Proves: local source of truth. The suggestion and summary are plain rules, not a model.

## 0:20 Go offline, do real work (one transaction, durable queue)
Menu (three dots), Demo controls, Offline on. Tasks tab, open "Change cereal shelf prices", Start task.
Say: "The task and the queued change are written in one database transaction, so either both exist or
neither does." Point at the "Offline, 1 waiting" pill and "Saved on phone".
Proves: one transaction, durable outbox.

## 0:50 Scan a shelf label, check the price (on the phone, no server)
Add, Scan, then "Try a sample label". The sheet shows the barcode that was decoded
("EAN-13 8904708857138, Sunflower oil 1 L") and the price read off the label by on-device text recognition:
"Price on label Rs 189.00, system price Rs 199.00, mismatch". Tap "Add to task". Mark complete.
Say: "Barcode and price are read on the phone with ML Kit. Nothing is uploaded. The photo is not kept, only the
code goes in as evidence." Point at "3 waiting" in the pill.
Proves: on-device vision as a helper, evidence added while offline.

## 1:30 Come back online (sync health)
Demo controls, Offline off. The pill says Syncing and clears. Open Activity.
Say: "Four numbers tell a manager if the phone is healthy: waiting, oldest waiting, last sync, needs
attention. Every row is APPLIED, first try."
Proves: FIFO drain, sync health.

## 1:50 Replay is safe (idempotent)
Demo controls, Replay last batch. A DUPLICATE row appears and nothing changes.
Say: "The phone made the id, so a resend cannot double it."
Proves: idempotent replay.

## 2:10 Two people, the last units
Demo controls, "Play: two people, last units". Tap Auto-play, or Next six times.
Say: "Asha and Ravi are both offline and both take the last two of three butters. Each removal is a fact, so
the server accepts both, the shelf goes to minus one, and the system opens a recount for a person." At the
end tap "Open Today": the recount task is there.
Optional chips: "Reserve the last 2" (the server decides in arrival order, so Asha is not confirmed) and
"Wrong phone clock" (a count stamped 3 hours ahead is kept, marked Needs review).
Proves: removals are facts, counts are observations, reservations are decided by the server, and the phone
clock never decides.

## 2:50 Close
"Same code on a tablet shows list and detail side by side. The engine is `:core`, plain Kotlin with 49 tests."
Conflict (Simulate manager edit, then complete the task) is in the back pocket if asked: the server's status
wins and the phone says so in words.

## Optional: real laptop server and a second person
Only if the laptop is welcome and the emulator is used. Run `scripts/server.sh` on the laptop. In the app:
Demo controls, "Sync with laptop server" on, then Offline on. Tap "Asha removes 2 butter" (saved on the phone,
not sent). On the laptop run `scripts/ravi.sh remove butter 2` then `scripts/ravi.sh sync`: Ravi is accepted,
the shelf shows 1. Turn Offline off on the phone: Asha's removal is sent and accepted, the shelf goes to -1 and
a recount task arrives in Today. `scripts/ravi.sh status` shows the same from the laptop. Details in
`TWODEVICE.md`. Use the in-app player if there is any doubt: it needs no laptop.

## What I would say if asked what is fake
The server (an in-process fake unless the laptop server is on), the photo and the upload. The camera and
scanner are real (CameraX and ML Kit), but on the emulator the "sample label" stands in for a real shelf. The
catalogue and system prices are seeded constants. The suggestions are rules, ready to be replaced by a model.
Background sync is WorkManager (the Activity screen says "Background sync: scheduled ..."), but the engine lives
in the app process, so a cold-started worker retries until the app is opened. Things I have not shipped are phrased
"I'd": I'd move the engine behind the worker so it runs with the app closed, I'd sync the catalogue, I'd move `:core`
to KMP if iOS comes later.

## New: flaky network, profile, theme

1. Demo controls, switch on Flaky network, then Offline. Finish two tasks (the Done check draws itself), then switch Offline off.
2. Today shows an Outbox card. Each waiting change floats up into the cloud while it sends. Chips fade in: Applied, Already had it (the reply was lost, the server ignored the repeat), Retry in N s, Needs you.
3. The counter reads "4 sent · 2 repeats ignored · 0 doubled". That is idempotency by op id, visible. The first send after you switch Flaky on always loses its reply, so it shows every time.
4. Tap the avatar for the profile sheet: System, Light or Dark theme, wallpaper colours (Android 12 and up), and a shared-phone hand-over to Ravi. Unsent changes keep their author; Activity shows "by Asha".
5. Author is kept in a local map keyed by op id, not on the wire. Theme and person are saved in SharedPreferences.

