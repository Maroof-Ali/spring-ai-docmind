# DocMind: learning notes

One section per finished phase.

## Phase 0: Foundation
- What it does: Turns the empty IntelliJ project into a Spring Boot 4.2 app with Java 25 and the Spring AI 2.1 BOM, clean JSON errors and a startup check for the Gemini API key. No AI calls yet.
- Key classes: `DocMindApplication`, `common.ApiError`, `common.GlobalExceptionHandler`, `config.ApiKeyStartupCheck`
- How it works:
  - `spring-boot-starter-parent` sets the versions of all Spring Boot libraries. The `spring-ai-bom` import does the same for Spring AI, so later starters need no version.
  - `@RestControllerAdvice` catches exceptions from every controller and returns an `ApiError` record as JSON. The stack trace goes only to the server log.
  - `ApiKeyStartupCheck` runs when the app is ready and warns if `GEMINI_API_KEY` is empty. It never prints the key.
  - Surefire skips tests tagged `live` or `eval` by default. Passing `-Dgroups=live` turns them back on (a Maven profile clears the exclude list).
- Try it: `http/phase-00-foundation.http`, for example `GET http://localhost:8091/actuator/health` returns `{"status":"UP"}`.
- Gotchas:
  - In Boot 4, `spring-boot-starter-web` is deprecated. The new name is `spring-boot-starter-webmvc`. The test starter is `spring-boot-starter-webmvc-test`, and `@WebMvcTest` moved to `org.springframework.boot.webmvc.test.autoconfigure`.
  - Port 8080 on this Mac is already used by another web server (`httpd`). Requests to 8080 got its HTML 404 page, not DocMind. So DocMind uses port 8091 (`server.port` in `application.yaml`).
  - The 500 test logs a full stack trace in the test output. That is expected: it shows the error is logged on the server but not sent to the client.
- Quota: 0 requests, 0 tokens.

## Phase 1: First chat with Gemini
- What it does: `GET /api/chat?message=` sends one question to Gemini (`gemini-3.5-flash-lite`) and returns `{"answer": ...}`. `GET /api/chat/info` shows the default model without calling the API.
- Key classes: `config.ChatConfig`, `chat.ChatController`, `config.GeminiErrorTranslator`, `common.AiErrorTranslator`, `common.AiFailure`
- How it works:
  - The starter `spring-ai-starter-model-google-genai` has auto-configuration: from the YAML it builds a Gemini `ChatModel` and a `ChatClient.Builder`. We only call `builder.build()`.
  - `ChatModel` is the low-level interface: one call to one provider (`call(Prompt)` -> `ChatResponse`). `ChatClient` is the fluent API on top (`prompt().user(..).call().content()`) that later adds system messages, advisors, memory, tools and structured output. Both are provider-neutral.
  - The key travels: env var `GEMINI_API_KEY` -> `${GEMINI_API_KEY:not-set}` in `application.yaml` -> `spring.ai.google.genai.api-key` -> the Google GenAI client. It is never in the repo or the logs.
  - `spring.ai.model.*: none` switches off the Gemini embedding, image, speech, transcription and decision models the starter would also create.
  - Gemini errors are turned into plain JSON: bad key -> 502, rate limit -> 429 "Free tier limit reached...", busy -> 503, network/timeout -> 504.
- Try it: `http/phase-01-chat.http`, for example `GET http://localhost:8091/api/chat?message=In one sentence, what is Spring AI?`
- Gotchas:
  - In 2.1 the old `spring.ai.google.genai.chat.options.*` names still exist but are marked deprecated. Use `spring.ai.google.genai.chat.model` and `.chat.max-output-tokens`.
  - With an empty API key the auto-configuration refuses to start ("Incomplete Google GenAI configuration"). So the default is `not-set`: the app starts, the startup check warns, and calls return the clear "API key" error.
  - Spring AI's Gemini model wraps SDK errors as `RuntimeException("Failed to generate content", ApiException)`. They are not Spring AI exception types, so the provider-specific mapping lives in `config/GeminiErrorTranslator` and `common/` stays provider-neutral.
  - Because of that, `spring.ai.retry.*` (which retries only `TransientAiException`) does **not** retry Gemini 503 errors. The retry + fallback from CLAUDE.md rule 5 needs our own code; best done in phase 2 when `gemini-3.8-flash` is added.
  - An invalid key comes back from Gemini as HTTP 400 `INVALID_ARGUMENT` "API key not valid", not 401.
  - A mocked `ChatModel` must stub `getOptions()`: `ChatClient` reads it on every call.
  - The starter also pulls the deprecated chat-memory auto-config. We do not use it; the Session API comes in phase 6.
- Quota: about 2 Gemini requests (1 live test, 1 manual question), a few hundred tokens. The fake-key test used no quota.
