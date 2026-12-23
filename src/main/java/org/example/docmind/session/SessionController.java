package org.example.docmind.session;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.SessionService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Phase 6: look at or delete a stored conversation. No API calls. */
@RestController
@RequestMapping("/api/chat/session")
public class SessionController {

    /** One stored message: who said it and what. */
    public record StoredMessage(String role, String text) {
    }

    private final SessionService sessionService;

    public SessionController(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    /** GET /api/chat/session/{id}: the messages the model will see next time (after compaction). */
    @GetMapping("/{id}")
    public ResponseEntity<List<StoredMessage>> messages(@PathVariable String id) {
        ConversationMemory.validId(id);
        if (sessionService.findById(id) == null) {
            return ResponseEntity.notFound().build();
        }
        List<Message> messages = sessionService.getActiveMessages(id);
        return ResponseEntity.ok(messages.stream()
                .map(m -> new StoredMessage(m.getMessageType().name(), m.getText()))
                .toList());
    }

    /** DELETE /api/chat/session/{id}: forget the conversation. Always 204, also if it did not exist. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        ConversationMemory.validId(id);
        if (sessionService.findById(id) != null) {
            sessionService.delete(id);
        }
        return ResponseEntity.noContent().build();
    }
}
