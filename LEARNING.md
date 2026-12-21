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
