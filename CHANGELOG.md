# Changelog

Releases are tagged on GitHub. This file lists the changes merged to `main` since the last tagged release (2026-07-24), newest first. PR numbers are in this repository.

## Unreleased, 2026-12-10

- #93 `designsystem` no longer carries the AI settings or the wallet button. They are now `designsystem-ai` (`AiSettingsSection`, `AiSettingsState`) and `designsystem-payments` (`WalletPayButton`). The migration steps are in `docs/designsystem-split.md`.
- #92 `designsystem` gains `StatusBanner`, built on the five status tones.
- #91 New `settings-testing` (`InMemorySettings`) and `network-testing` (`FakeConnectivityChecker`) fixture modules.
- #90 New `offline-outbox-testing` with in-memory `OpOutboxDao` and `SubmitDraftDao`, held to the real Room DAOs by a contract suite. `OpOutboxDao` is no longer annotated `@Dao`; apps declare their own Room DAO.
- #89 `OpOutbox.discard(id)` and `OpOutbox.clear()`.
- #88 `samples/field-ops`, a standalone sample app for the outbox and sync modules.
- #87 `offline-sync` gains the wasmJs target.
- #86 Every Android module compiles against Android 37.2.
- #85 New `offline-sync` module: batches, backoff with jitter, a conflict policy as data, a change-feed pull and dead-lettering. Outbox entity columns and Room 3 came with it.
- #84 `designsystem` gains a palette layer, status tones and one motion scale.
