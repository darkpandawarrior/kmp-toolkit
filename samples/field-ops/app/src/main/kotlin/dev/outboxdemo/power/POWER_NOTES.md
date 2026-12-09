# Power branch notes: manager review and "Ask the store"

Everything lives in `app/src/main/kotlin/dev/outboxdemo/power/`. Call sites outside it:
`MainActivity.kt` (one `PowerLayer(...)` line), `DemoViewModel.kt` (`server` made `internal`, and a
`PowerState.reset()` line in `resetDemo`). No change to :core, :shared-ui or iosApp.

## What is real
- Approve and Send back call `FakeStoreServer.approve` / `reject`, which run the real `TaskStateMachine`
  (SUBMITTED to APPROVED or REJECTED, server only). The phone gets the change through the normal pull
  (`vm.syncNow()`).
- Reopen works with no new code: the state machine already allows REJECTED to IN_PROGRESS from the device,
  so a sent-back task shows "Redo task" and can be completed again.
- The Review list reads the server's tasks and evidence, not the phone's.
- "Ask the store" answers from the local task list and outbox depth with a fixed matcher. It cannot invent facts.

## What is simulated
- Manager identity: "Meera" is a constant. There is no sign-in and no role on the server. "View as manager" is a
  switch in the phone UI, not a permission.
- The send-back reason and the approver's name live in the phone's memory (`PowerState`). The server task has no
  field for them, so they are lost on restart. Real version: add `reviewNote` and `reviewedBy` to the task and
  the sync payload, set by an authenticated manager endpoint.
- Photo thumbnails are coloured tiles taken from the photo hash. The demo photo is itself simulated (no image
  bytes). Real version: show the uploaded image from object storage.
- "Done by" maps the device id `this-phone` to "Asha K.". Real version: the evidence carries the user id.
- The Sent back and Approved cards sit above the nav bar on Today, not inside the list order. Moving a sent-back
  task to the top of the Today list needs a change in `TodayScreen` ordering, which this lane did not touch.
- The manager and Ask buttons are floating buttons on Today, not an entry in the demo tools sheet or a profile
  sheet, to avoid conflicts with the other branches.
- Review refreshes by polling the fake server every 0.7 s. Real version: a push or a normal pull.

## Not built
- On-device phrasing with ML Kit GenAI. `com.google.mlkit:genai-prompt` does resolve on maven.google.com, but
  adding it needs a Gradle dependency, an availability check and a download flow. The answer label is always
  "Answered from today's tasks". Real version: run the computed facts through the on-device model only to reword,
  label it "Answered on this phone", and fall back to the template when the model is not available.
- "What did Ravi do" answers from who the task is assigned to and its status. There is no per-person activity log.
