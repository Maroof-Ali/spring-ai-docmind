package org.example.docmind.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.example.docmind.common.AiFailure;
import org.example.docmind.common.AiFailureResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Phase 3: stream the answer as server-sent events (SSE) while the model writes it.
 *
 * Events:
 * - "chunk"   {"text": "..."}               a piece of the answer
 * - "done"    {}                            the answer is complete
 * - "failure" {"status": 429, "message": ...} something went wrong after the stream started
 *
 * We do not use the event name "error": the browser's EventSource already uses it for
 * connection problems, and the two would get mixed up.
 */
@RestController
public class StreamController {

    private static final Logger log = LoggerFactory.getLogger(StreamController.class);

    private final ResilientChat resilientChat;
    private final AiFailureResolver aiFailures;

    public StreamController(ResilientChat resilientChat, AiFailureResolver aiFailures) {
        this.resilientChat = resilientChat;
        this.aiFailures = aiFailures;
    }

    /** GET /api/chat/stream?message=Tell me a story&model=lite */
    @GetMapping(path = "/api/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> stream(@RequestParam @NotBlank @Size(max = 2000) String message,
                                                @RequestParam(required = false) String model) {
        // Checked before the stream starts, so a bad value is still a normal JSON 400.
        ModelChoice choice = ModelChoice.parse(model);

        Flux<ServerSentEvent<Object>> chunks = resilientChat.stream(choice, p -> p.user(message))
                .filter(piece -> piece != null && !piece.isEmpty())
                .map(piece -> event("chunk", new StreamChunk(piece)));

        return chunks
                .concatWith(Mono.fromSupplier(() -> event("done", Map.of())))
                .onErrorResume(ex -> Mono.just(failureEvent(ex)));
    }

    private ServerSentEvent<Object> failureEvent(Throwable ex) {
        AiFailure failure = aiFailures.resolve(ex).orElseGet(() -> {
            log.error("Unexpected error while streaming", ex);
            return new AiFailure(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong. Check the server log.");
        });
        log.warn("Stream failed: {} -> {}", ex.getMessage(), failure.status());
        return event("failure", new StreamFailure(failure.status().value(), failure.message()));
    }

    private static ServerSentEvent<Object> event(String name, Object data) {
        return ServerSentEvent.builder(data).event(name).build();
    }
}
