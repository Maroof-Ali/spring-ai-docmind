package org.example.docmind.decision;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Phase 16: grounding and confidence checks. */
@RestController
@RequestMapping("/api/decision")
public class DecisionController {

    /** If answer is empty, DocMind answers the question with RAG first and checks its own answer. */
    public record CheckRequest(@NotBlank @Size(max = 1000) String question, String answer) {
    }

    private final GroundingService grounding;

    public DecisionController(GroundingService grounding) {
        this.grounding = grounding;
    }

    @PostMapping("/grounded")
    public GroundingCheck grounded(@Valid @RequestBody CheckRequest request) {
        return request.answer() == null || request.answer().isBlank()
                ? grounding.askAndCheck(request.question())
                : grounding.checkAnswer(request.question(), request.answer());
    }
}
