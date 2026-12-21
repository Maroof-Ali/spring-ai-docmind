# CLAUDE.md: DocMind, an AI learning app

This file tells the coding agent how to build this project. Read all of it before you change anything.

## 1. What this project is

DocMind is a Spring Boot app that answers questions about the owner's own documents (PDFs, Markdown, text). The project exists to **learn every major AI feature in a Java app**. Each feature is built as its own phase, in its own package, with its own endpoint, test and short explanation.

The owner is learning. Clear, simple code beats clever code. Explain what you build.

**Environment limits:** the owner's Mac is locked down by company IT. Ollama does not run, and Docker may not be allowed. **Do not add anything that needs a local install or a running service.** Everything must run with only Java, Maven and an internet connection to the Google Gemini API.

**Budget: zero.** The owner has no paid API credit. The app uses the **free tier of the Gemini API**. Respect its rate limits (requests per minute and per day, shown at aistudio.google.com/rate-limit). On the free tier Google may use prompts to improve its products, so **only public or made-up documents go in `docs-sample/`**, never company or private files.

## 2. Tech stack (checked 2026-12-20)

| Item | Version / choice | Notes |
| --- | --- | --- |
| Java | 25 | Use records, `var`, text blocks, pattern matching where they help readability |
| Build | Maven | Use `./mvnw` if the wrapper exists, else `mvn` |
| Spring Boot | 4.2.x | Spring AI 2.1 is built on Boot 4.2 |
| Spring AI | 2.1.x via `spring-ai-bom` | Main AI framework |
| Chat model | Google Gemini via `spring-ai-starter-model-google-genai` (Gemini Developer API, free tier) | `gemini-3.5-flash-lite` by default (Google's recommended model for new keys). `gemini-3.8-flash` for harder tasks (exists on the owner's key but is often busy: HTTP 503). **Do not use `gemini-2.5-*`: Google returns 404 "no longer available to new users"**, and it is the Spring AI default, so always set the model explicitly. If a model is rejected, call `GET /v1beta/models` and pick the newest free Flash model. Key in env var `GEMINI_API_KEY` |
| Embeddings | `spring-ai-starter-model-transformers` (ONNX, runs inside the JVM) | Model `all-MiniLM-L6-v2`, 384 dimensions. Runs locally, so it uses no API quota. No install needed. Fallback if the model download is blocked: Gemini embeddings (`gemini-embedding-2`, free tier) via the Spring AI Google GenAI embedding starter (check its name in the docs) |
| Vector store | `SimpleVectorStore` (in memory, saved to `data/vectors.json`) | No Docker needed. Optional upgrade to pgvector later, only if Docker works |
| Session storage | `spring-ai-starter-model-session-jdbc` on an H2 file database (`data/docmind-db`) | No Docker needed |
| LangChain4j | latest `langchain4j-bom` + Spring Boot 4 starters (beta) + `langchain4j-google-ai-gemini` | Phase 17 only, for comparison |
| Future option | Anthropic Claude (`spring-ai-starter-model-anthropic`) | Only when the owner has API credit. Keep code provider-neutral so this is a config change |

**Before you add any dependency, check the version on Maven Central and the API in the official docs for that exact version.** Do not rely on memory. Spring AI changed a lot between 1.x and 2.x, and most blog posts show 1.x.

If the existing `pom.xml` uses a different Spring Boot version, upgrade it to 4.2.x first and tell the owner.

## 3. Hard rules

1. **Never use these deprecated or removed APIs**
   - `ChatMemory`, `MessageWindowChatMemory`, `MessageChatMemoryAdvisor`, `ChatMemoryRepository` (deprecated in 2.1). Use the Session API (`SessionService`, `SessionAdvisors`).
   - `.options` inside property names (removed in 2.0). Example: `spring.ai.google.genai.chat.model`, not `spring.ai.google.genai.chat.options.model`.
   - `OllamaOptions` / `.options` property segments, and any 1.x Vertex AI Gemini starter (`spring-ai-starter-model-vertex-ai-gemini`). Use `spring-ai-starter-model-google-genai`.
   - If you build a Google GenAI `Client` by hand, set API version `v1beta`. The SDK default `v1` rejects function calling and JSON output. The auto-configured client already uses `v1beta`.
2. **No secrets in the repo.** The API key comes from the environment only: `spring.ai.google.genai.api-key: ${GEMINI_API_KEY}`. Never write a key into YAML, code, tests, logs or commit messages. `.gitignore` must cover `.env`, `*.local.yaml`, `target/`, `.idea/`, `data/`, `.model-cache/`.
3. **No local services.** No Ollama, no Docker, no external database unless the owner says Docker works.
4. **Provider-neutral code.** Only classes in `config/` (and `lc4j/` for LangChain4j) may import provider packages (`google`, `genai`). Everything else uses `ChatClient`, `ChatModel`, `EmbeddingModel`, `VectorStore`. This keeps the app ready to switch to Claude later with a config change.
5. **Stay inside the free tier.** `spring.ai.google.genai.chat.max-output-tokens: 1024` unless a phase needs more. Never write loops that call the API without a hard limit. Add a simple client-side throttle (for example, a `Semaphore` plus a small delay) so batch jobs in phases 10, 15 and 18 don't hit the per-minute limit. Turn HTTP 429 (rate limit) into a clear message: "Free tier limit reached, wait a minute or try tomorrow". Free models often return HTTP 503 "high demand": retry up to 3 times with backoff (Spring AI `spring.ai.retry.*` settings), and if `gemini-3.8-flash` still fails, fall back to `gemini-3.5-flash-lite` and log it.
6. **Treat model output and tool arguments as untrusted input.** Validate them. File tools must only read inside `docs-sample/` (block `..`, absolute paths and symlinks outside it).
7. **Every endpoint returns clean errors.** Map API errors (bad key, no credit, rate limit, timeout), refusals (`ContentFilteredException`, `GuardrailRefusalException`) and parse failures to a JSON error with a 4xx/5xx status and a plain message. No stack traces to the client.
8. **Tests must not call the real API by default.** Mock `ChatModel` for unit tests. Tests that call Gemini are tagged `@Tag("live")` or `@Tag("eval")` and are excluded from `./mvnw test`.
9. **One phase at a time.** Finish a phase, run its checks, update `LEARNING.md`, then **stop and wait for the owner** before the next phase.

## 4. Project layout

Group code by feature. Replace `com.example.docmind` with the package already used in the project.

```
docmind/
├── pom.xml
├── CLAUDE.md                    # this file
├── LEARNING.md                  # one short section per finished phase
├── COMPARISON.md                # phase 18 report
├── docs-sample/                 # the owner's test documents
├── data/                        # vectors.json, H2 database (git-ignored)
├── http/                        # .http request files for IntelliJ's HTTP client, one per phase
└── src/main/java/com/example/docmind/
    ├── config/        # ChatClient beans, model wiring
    ├── common/        # error handling, shared DTOs
    ├── chat/          # phases 1-3
    ├── extract/       # phase 4
    ├── vision/        # phase 5
    ├── session/       # phase 6
    ├── tools/         # phase 7
    ├── ingest/        # phase 8
    ├── rag/           # phase 9
    ├── agents/        # phase 10
    ├── mcp/           # phase 11 (server) and mcp/client (phase 12)
    ├── guard/         # phase 13
    ├── observe/       # phase 14
    ├── eval/          # phases 15 and 18
    ├── decision/      # phase 16
    └── lc4j/          # phase 17 (LangChain4j)
src/main/resources/
    ├── application.yaml          # all shared settings
    ├── application-mcp.yaml      # phase 11: no web server, no console logging
    └── prompts/                  # *.st prompt templates
```

## 5. Commands

```bash
echo $GEMINI_API_KEY | cut -c1-6         # check the key is set (prints only the start)
./mvnw spring-boot:run
./mvnw test                               # unit tests, no API calls
./mvnw test -Dgroups=live                 # tests that call Gemini (uses free quota)
./mvnw test -Dgroups=eval                 # evaluation suite (uses a lot of free quota; run rarely)
```

## 6. Build phases

Each phase: build it, add a `.http` file in `http/` to try it, add at least one test, run `./mvnw test`, then write a `LEARNING.md` section (see section 7). Commit with the message given. Then stop.

### Phase 0: Foundation
- Align `pom.xml`: Boot 4.2.x, Java 25, `spring-ai-bom` 2.1.x, `spring-boot-starter-web`, `spring-boot-starter-actuator`, `spring-boot-starter-validation`.
- Add `.gitignore`, `docs-sample/` with a README, empty `LEARNING.md`.
- Global `@RestControllerAdvice` for clean JSON errors.
- A startup check that logs a clear warning if `GEMINI_API_KEY` is missing (never log the key).
- Commit: `chore: project foundation`

### Phase 1: First chat with Gemini
- Starter `spring-ai-starter-model-google-genai`. Settings: `spring.ai.google.genai.api-key: ${GEMINI_API_KEY}`, `spring.ai.google.genai.chat.model: gemini-3.5-flash-lite`, `spring.ai.google.genai.chat.max-output-tokens: 1024`.
- `GET /api/chat?message=` and `GET /api/chat/info` (active model).
- A `live` test that sends "Reply with the word OK" and checks the answer.
- Learn: `ChatModel` vs `ChatClient`, auto-configuration, how the API key reaches the app.
- Commit: `feat(chat): first chat endpoint with gemini`

### Phase 2: Prompts
- Default system message via `ChatClient.Builder.defaultSystem(...)`.
- `POST /api/chat/explain` `{topic, level}` filled from `prompts/explain.st`.
- Try temperature 0.0 vs 1.5 on the same question (Gemini supports it) and note the difference.
- Per-request model choice: `?model=flash` switches to `gemini-3.8-flash` with `GoogleGenAiChatOptions` (check the exact options class name in the docs).
- Learn: system vs user messages, `PromptTemplate`, model options, request options vs default options.
- Commit: `feat(prompt): system message and prompt templates`

### Phase 3: Streaming
- `GET /api/chat/stream` returns `Flux<String>` as `text/event-stream`.
- A tiny `static/stream.html` page using `EventSource`.
- Learn: `Flux`, server-sent events, why streaming feels faster.
- Commit: `feat(chat): streaming answers`

### Phase 4: Structured output
- Record `DocSummary(String title, List<String> topics, List<String> keyPoints, Level difficulty)`.
- `POST /api/extract/summary` and a list variant using `ParameterizedTypeReference`.
- Enable `StructuredOutputValidationAdvisor` retry. Handle `ContentFilteredException`.
- Learn: `entity(...)`, `responseEntity(...)`, output converters, Gemini JSON mode (`response-mime-type: application/json`).
- Commit: `feat(extract): structured output to records`

### Phase 5: Multimodal (images and PDFs)
- `POST /api/vision/describe` takes an uploaded image and a question, sends it as `Media` in the user message.
- `POST /api/vision/pdf` sends a small PDF directly to Gemini (`application/pdf`) and compares the answer with the RAG answer from phase 9 later.
- Limit upload size to 5 MB.
- Learn: media in messages, image size and token cost.
- Commit: `feat(vision): ask questions about images`

### Phase 6: Conversation memory (Session API)
- Header `X-Session-Id` identifies a conversation.
- `spring-ai-starter-model-session-jdbc` with H2 file database (`jdbc:h2:file:./data/docmind-db`), `spring.ai.session.repository.jdbc.initialize-schema: always`.
- Compaction: `TurnCountTrigger(20)` + `WindowCompactionStrategy` keeping the last 10 turns.
- `DELETE /api/chat/session/{id}`.
- Learn: models are stateless, what an advisor is, compaction, why memory raises cost.
- Commit: `feat(session): per-conversation memory with compaction`

### Phase 7: Tool calling
- `DateTimeTools.now()`, `FileTools.listDocuments()`, `FileTools.readDocument(name)` (max 4,000 chars, path guard).
- `NoteTools.deleteNote(name)` with `@Tool(requiresConfirmation = true)` to show the approval flow.
- Log every tool call with name, arguments and duration.
- Learn: `@Tool`, `@ToolParam`, `ToolContext`, `ToolCallingAdvisor`, tool call limits.
- Commit: `feat(tools): tools with path guard and confirmation`

### Phase 8: Embeddings, vector store, ingestion
- `spring-ai-starter-model-transformers` for embeddings. Set `spring.ai.embedding.transformer.cache.directory: ./.model-cache` so the 80 MB model downloads only once. If the download is blocked by the network, stop and tell the owner (the fallback is to download `model.onnx` and `tokenizer.json` by hand and point the `model-uri` / `tokenizer.uri` settings at local files).
- `SimpleVectorStore` bean, loaded from `data/vectors.json` at startup if it exists, saved after each ingest.
- `spring-ai-pdf-document-reader` for PDFs, `MarkdownDocumentReader`, `TextReader`.
- `POST /api/ingest`: read `docs-sample/`, split with `TokenTextSplitter`, add metadata `source` and `page`, store. Re-running must not duplicate (delete by `source` first or use stable ids).
- `GET /api/search?q=&k=5` returns chunks with `getScore()`.
- Learn: embeddings, chunk size and overlap, metadata, similarity search, why a real vector database matters at scale.
- Commit: `feat(ingest): document ingestion with local embeddings`

### Phase 9: RAG
- `POST /api/ask` with `QuestionAnswerAdvisor` (artifact `spring-ai-vector-store-advisor`), top-k 4, threshold 0.5.
- Second version with `RetrievalAugmentationAdvisor` (artifact `spring-ai-rag`) + `RewriteQueryTransformer` + `ContextualQueryAugmenter`.
- Return `{answer, sources:[{file, page}]}`. If nothing matches, say so; never invent.
- Optional filter by `source`. Works with session memory for follow-ups.
- Create `src/test/resources/eval/questions.json`: 10 questions with expected answer and source (ask the owner to confirm them).
- Learn: retrieve-then-generate, thresholds, query rewriting, filters.
- Commit: `feat(rag): answers from documents with sources`

### Phase 10: Agentic workflows
- Implement the 5 common patterns as small services, each with an endpoint:
  - **Chain:** summarise doc, then extract action items, then format.
  - **Routing:** classify a question (chat / RAG / tools) and send it to the right handler.
  - **Parallel:** summarise several documents at once and merge.
  - **Orchestrator-workers:** one call plans sub-tasks, workers run them, results are combined.
  - **Evaluator-optimizer:** one call drafts, another critiques, loop at most 3 times.
- Log the number of API calls per request.
- Learn: when a workflow beats one big prompt, cost of extra calls.
- Commit: `feat(agents): agentic workflow patterns`

### Phase 11: MCP server
- `spring-ai-starter-mcp-server` with `spring.ai.mcp.server.stdio: true` under profile `mcp` (`spring.main.web-application-type: none`, banner off, console logging off, log to file).
- Expose `@McpTool` methods `searchDocuments`, `listDocuments`, `readDocument` by reusing phase 7 and 8 services.
- Document in `LEARNING.md` how to add it to Claude Desktop's config (absolute paths to `java` and the jar).
- Stretch: Streamable HTTP with `spring-ai-starter-mcp-server-webmvc` and `spring.ai.mcp.server.protocol: MODERN`.
- Commit: `feat(mcp): expose document tools as MCP server`

### Phase 12: MCP client
- Connect DocMind to a second, simple MCP server and pass its tools to `ChatClient`. Prefer one that needs no install (for example, a second Spring Boot MCP server in a test module, or a remote Streamable HTTP server). Do not use `npx`-based servers unless the owner confirms Node works.
- Check the current client starter name, transports and `protocol` setting in the 2.1 docs first.
- Learn: the client side of MCP, trusting outside tools.
- Commit: `feat(mcp): use tools from another MCP server`

### Phase 13: Guardrails and safety
- `SafeGuardAdvisor` with a word list; handle `GuardrailRefusal`.
- Input checks: max prompt length, flag prompt-injection phrases in ingested documents, mask emails and phone numbers before they reach the model.
- Rate limit per session id (simple in-memory counter).
- Learn: prompt injection (especially through RAG documents), PII, layered guardrails.
- Commit: `feat(guard): guardrails and input safety`

### Phase 14: Observability and cost
- Actuator metrics `gen_ai.client.token.usage` and `gen_ai.client.operation`.
- `SimpleLoggerAdvisor` in dev only. Prompt content logging off by default.
- `CostCalculator` with a price table in YAML (USD per million tokens). On the free tier the real cost is $0, so show both "actual: $0" and "what it would cost on the paid tier" using paid prices from ai.google.dev/pricing (and Claude prices for comparison). Also count requests per minute and per day against the free limits. Add headers `X-Tokens-In`, `X-Tokens-Out`, `X-Cost-USD`, `X-Duration-Ms` on AI endpoints.
- `GET /api/usage` shows total tokens and cost since startup.
- `GET /api/usage` also shows requests used today vs the free daily limit.
- Learn: what to measure, how cost and quota use grow with memory and RAG context.
- Commit: `feat(observe): token, latency and cost tracking`

### Phase 15: Evaluation
- JUnit suite tagged `eval` that runs `questions.json` through the `/api/ask` logic and scores with `RelevancyEvaluator` and `FactCheckingEvaluator`, using the default Gemini Flash model as judge. Throttle calls; 10 questions x 3 calls stays well inside the free daily limit.
- Print a per-question table and total score. Save to `target/eval-report.md`.
- Learn: model-as-judge, its limits, using scores to compare changes, and why judging with the same model family is weaker.
- Commit: `test(eval): rag evaluation suite`

### Phase 16: Decision models (new in Spring AI 2.1)
- Check which providers support `DecisionModel` in the 2.1 docs. If none work with only a Gemini key, explain why in `LEARNING.md`, and instead show the same idea (yes/no "is this answer grounded?" and a 1-5 confidence score) with structured output from phase 4.
- Commit: `feat(decision): grounding and confidence checks`

### Phase 17: LangChain4j comparison
- Add `langchain4j-bom`, `langchain4j-google-ai-gemini` and `langchain4j-embeddings-all-minilm-l6-v2` (in-process embeddings, no install) in package `lc4j`. Avoid bean clashes with Spring AI (separate config class, qualified beans, or a profile `lc4j`).
- Rebuild three features with LangChain4j AI Services: chat (`/api/lc4j/chat`), structured output, and RAG with LangChain4j's in-memory embedding store.
- Write a table in `LEARNING.md`: lines of code, clarity, features, docs quality, what each does better.
- Commit: `feat(lc4j): langchain4j versions of chat, extract and rag`

### Phase 18: Model and framework comparison
- Run chat, structured output, tools and RAG on `gemini-3.5-flash-lite` and `gemini-3.8-flash`, through both Spring AI and LangChain4j, 3 runs each. Throttle to stay under the free per-minute limit.
- Write `compare-results.csv` (model, framework, task, correct, time, tokens, cost) and `COMPARISON.md` (table + 5 to 10 conclusions).
- Commit: `feat(eval): model and framework comparison report`

### Later, when budget or IT rules allow
- Swap `SimpleVectorStore` for pgvector (`spring-ai-starter-vector-store-pgvector`, Docker image `pgvector/pgvector:pg17`). Re-ingest, because the store changes.
- Add Claude (`spring-ai-starter-model-anthropic`, model `claude-haiku-5-5`) as a second provider with Spring profiles, and repeat phase 18. Note: Anthropic in Spring AI 2.1 does not accept temperature, top-p or top-k.
- Add Ollama as a local provider if IT allows it.

## 7. LEARNING.md format (after every phase)

```
## Phase N: <name>
- What it does: 1-2 sentences
- Key classes: list
- How it works: 3-5 bullet points in plain English
- Try it: the .http file and one example request
- Gotchas: what went wrong or surprised us
- Quota: rough number of requests and tokens used while building this phase
```

## 8. How to work

- Before coding a phase, show a short plan (files to create or change) and wait for approval.
- Keep diffs small. No unrelated refactors.
- If a class or property from this file doesn't exist in the current version, stop, find the current name in the official docs, and tell the owner what changed.
- If you hit the free-tier rate limit, wait and retry once; if it keeps failing, stop and tell the owner.
- If a download or network call is blocked, stop and report the exact error. Don't try workarounds that change system settings.
- Use simple English in comments and docs.
