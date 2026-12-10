# designsystem split: consumer notes

`:designsystem` used to depend on `:ai`, `:llm-chat`, `:result` and `:payments-api`, so an app that wanted a
status banner also got the AI stack and the payments contract on its classpath. It now has no project
dependencies. The two feature areas that needed them are their own modules.

| Moved | From | To | Targets |
|---|---|---|---|
| `AiSettingsSection`, `AiSettingsState`, `AiSettingsUiState`, `AiConsentStore`, `InMemoryAiConsentStore`, the row types | `:designsystem` | `:designsystem-ai` | android, ios, jvm, wasmJs |
| `WalletPayButton`, `GooglePayButtonRenderer`, the Apple Pay actual | `:designsystem` | `:designsystem-payments` | android, ios |

**No import changes.** Both modules keep their packages (`com.siddharth.kmp.designsystem.ai` and
`com.siddharth.kmp.designsystem`), so `import com.siddharth.kmp.designsystem.ai.AiSettingsSection` and
`import com.siddharth.kmp.designsystem.googlePayButtonModule` stay exactly as they are. What changes is Gradle.

## What a consumer does

1. **Uses `AiSettingsSection` or `AiSettingsState`:** add `com.siddharth.kmp:designsystem-ai` to the module that
   imports them, next to `designsystem`. It exposes `:ai`, `:llm-chat` and `:result` as `api`, because those types
   are in its signatures. A module that already declares them directly can keep doing so.
2. **Uses `WalletPayButton` directly:** add `com.siddharth.kmp:designsystem-payments` (android and ios source sets
   only). It exposes `:payments-api` as `api`.
3. **Uses `designsystem-wallet-gms`:** nothing. It depends on `designsystem-payments` now, which comes with it.
4. **Builds the toolkit as an included build with explicit `dependencySubstitution`** (every app in the family
   does): add a line for each new module you use, for example
   `substitute(module("com.siddharth.kmp:designsystem-ai")).using(project(":designsystem-ai"))`.
5. **Used `designsystem` only for primitives, tokens, the theme or `StatusBanner`:** nothing, and the classpath
   gets smaller. `:payments-api` no longer arrives through `designsystem`'s old `api` edge, so a module that used
   `com.siddharth.kmp.paymentsapi` without declaring it must now declare it.
6. **Has a dependency-guard baseline** over a runtime classpath that included `designsystem`: regenerate it and
   read the diff. The edges to `:ai`, `:llm-chat`, `:result` and `:payments-api` leave for any module that does not
   add `designsystem-ai` or `designsystem-payments`.
