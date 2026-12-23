# DocMind: model and framework comparison (phase 18)

Run on 2026-12-23 with `ModelComparisonTest` (`./mvnw test -Dgroups=eval -Dtest=ModelComparisonTest`).
Raw data: `compare-results.csv` (one line per task run). "Cost" is what the tokens would cost on the
**paid** tier (prices in `application.yaml`); the real cost on the free tier is $0.

## Tasks

| Task | Input | Counted as correct when |
| --- | --- | --- |
| chat | "What is 17 + 25? Reply with the number only." | the answer contains 42 |
| structured | the whole coffee handbook -> `DocSummary` record | it parses, has a title and a level, 3-6 topics and 3-5 key points |
| tools | "Read acme-coffee-handbook.md with your tools and tell me how many grams of coffee go into an espresso." | `readDocument` was called and the answer contains 18 |
| rag | run 1: holiday days, run 2: espresso grams and time, run 3: Saturday/Sunday hours | the answer has every expected fact |

Same model settings on both sides: 1024 max output tokens, 60 s timeout, 3 tries, same prompts and RAG rules, same throttle.

## Results: gemini-3.5-flash-lite (complete, 3 runs each)

| Framework | Task | Correct | Median time (ms) | Calls | Tokens in / out (avg) | Paid-tier cost per run (USD) |
| --- | --- | --- | --- | --- | --- | --- |
| Spring AI | chat | 3/3 | 1847 | 1 | 81 / 2 | 0.000029 |
| LangChain4j | chat | 3/3 | 764 | 1 | 81 / 2 | 0.000029 |
| Spring AI | structured | 3/3 | 1415 | 1 | 431 / 160 | 0.000530 |
| LangChain4j | structured | 3/3 | 2916 | 1 | 435 / 157 | 0.000522 |
| Spring AI | tools | 3/3 | 8178 | 2 | 1261 / 34 | 0.000464 |
| LangChain4j | tools | 3/3 | 3707 | 2 | 693 / 36 | 0.000299 |
| Spring AI | rag | 3/3 | 4045 | 1 | 314 / 21 | 0.000148 |
| LangChain4j | rag | 3/3 | 1841 | 1 | 337 / 21 | 0.000155 |

**24 / 24 correct on both frameworks.** All 48 lite rows took about 36 Gemini requests.

## Results: gemini-3.8-flash (incomplete: free-tier quota)

The first run used up the free quota of `gemini-3.8-flash` on this key. Google's 429 errors name the limits:
**5 requests per minute and 20 requests per day** (`generate_content_free_tier_requests`). Only the first
round got real answers:

| Framework | Task (run 1) | Result |
| --- | --- | --- |
| Spring AI | chat | correct, 36 s |
| Spring AI | structured | correct after 4 calls and 121 s: flash was busy (503) 3 times, then **fell back to lite** |
| Spring AI | tools | correct after 8 calls, partly on lite (fallback again) |
| Spring AI | rag | failed: 429, per-minute limit |
| LangChain4j | chat, rag | failed: 429 |
| LangChain4j | structured, tools | failed: 503 "high demand" after its own retries (49 s and 72 s) |

Runs 2 and 3 failed on both frameworks with 429 (daily limit). These rows are in the CSV with their errors.
To finish this half on a fresh day (the limit resets at midnight Pacific time), run one round, which fits in 20 requests:

```bash
./mvnw test -Dgroups=eval -Dtest=ModelComparisonTest -Dcompare.models=flash -Dcompare.runs=1 -Dcompare.rpm=4
```

It writes `target/compare-results-partial.csv`; add those lines to `compare-results.csv`.

## Conclusions

1. **On the small free model, both frameworks are equally correct** (24/24 each). For these tasks the model matters more than the framework.
2. **Token use is almost the same**, because the prompts are the same: chat 81 tokens in, RAG 314 vs 337, structured 431 vs 435. A framework does not make a prompt cheaper; what you put into it does.
3. **The one real difference is tools:** Spring AI sent 1261 input tokens and LangChain4j 693 for the same question. Our Spring AI `ToolAgent` offers 6 tools (date, list and read documents, save, list and delete notes) and a longer system message; the LangChain4j version offers only 2 (list and read documents). Every tool definition is sent with every call, so **more tools cost more tokens on every request**.
4. **Time is mostly Gemini, not the framework.** Medians are 1-8 s on both sides, and single runs jump to 45-63 s when Gemini is slow. 3 runs are too few to call one framework faster.
5. **`gemini-3.8-flash` is not usable for batch work on the free tier** of this key: 5 per minute and 20 per day, and it was often busy (503). Lite handled everything here correctly, so it is the right default (as CLAUDE.md already says).
6. **Fallback changes what you measure.** Spring AI's `RetryAdvisor` falls back to lite after 3 busy answers, so a "flash" run can be answered by lite (see `models_used`). That is good for users and bad for benchmarks: always record which model actually answered.
7. **LangChain4j needed two Gemini-specific settings for tools:** `returnThinking(true)` and `sendThinking(true)`. Without them Gemini 3 rejects the second turn of every tool call with HTTP 400 "Function call is missing a thought_signature". Spring AI's Gemini module handled this without any setting.
8. **Cross-cutting code is easier in Spring AI:** throttle, retry, fallback, guards and usage counting are advisors and apply to every call. In LangChain4j we wrapped calls by hand and used a `ChatModelListener` to count the requests inside a tool loop. LangChain4j runs the whole tool loop inside one method call, so a throttle around it cannot see each request.
9. **Errors are clearer in LangChain4j** (`RateLimitException`, `InternalServerException`). Spring AI's Gemini module wraps SDK errors in a plain `RuntimeException("Failed to generate content")`, so DocMind needs its own translator (`GeminiErrorTranslator`) to find the 429 or 503 inside.

## Limits of this comparison

- 3 runs per cell and simple "contains" checks: enough to spot big differences, not small ones.
- Two small made-up documents; real documents would test retrieval much harder.
- The Spring AI code has more features (sessions, filters, guard advisors), so it is not an equal-lines comparison (see LEARNING.md phase 17).
