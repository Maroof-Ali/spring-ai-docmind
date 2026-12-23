package org.example.docmind.agents;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Pattern 5, evaluator-optimizer: one call writes a draft, another call grades it against clear
 * criteria, and the feedback goes into the next draft. Hard limit: 3 rounds (each round = 2 calls).
 * Works well when "good" can be described, like the rules below.
 */
@Service
public class EvaluatorOptimizerWorkflow {

    static final int MAX_ROUNDS = 3;

    private static final String CRITERIA = """
            1. At most 60 words.
            2. Friendly and professional, no exclamation marks.
            3. Mentions every fact the task asks for, with exact times and numbers.
            4. Ends with a clear next step for the reader.""";

    public record Critique(@JsonPropertyDescription("true only if the draft meets every criterion") boolean pass,
                           @JsonPropertyDescription("1 (poor) to 5 (excellent)") int score,
                           @JsonPropertyDescription("Concrete problems to fix; empty when pass is true") List<String> issues) {
    }

    public record Round(int round, String draft, Critique critique) {
    }

    public record Output(String finalDraft, boolean passed, List<Round> rounds) {
    }

    private final Workflows ai;

    public EvaluatorOptimizerWorkflow(Workflows ai) {
        this.ai = ai;
    }

    public Output run(String task, List<String> steps) {
        List<Round> rounds = new ArrayList<>();
        String draft = null;
        Critique critique = null;
        for (int round = 1; round <= MAX_ROUNDS; round++) {
            String prompt = draft == null
                    ? "Task: " + task
                    : "Task: " + task + "\n\nYour previous draft:\n" + draft
                      + "\n\nFix these issues:\n- " + String.join("\n- ", critique.issues());
            draft = ai.text("You write short messages. Follow these rules:\n" + CRITERIA + "\nOutput only the message.",
                    prompt, 0.7);
            critique = ai.entity("""
                            You are a strict reviewer. Check the draft against each criterion and list every problem.
                            Criteria:
                            """ + CRITERIA,
                    "Task: " + task + "\n\nDraft:\n" + draft, Critique.class);
            if (critique.issues() == null) {
                critique = new Critique(critique.pass(), critique.score(), List.of());
            }
            rounds.add(new Round(round, draft, critique));
            steps.add(round + ". draft + review: score " + critique.score() + (critique.pass() ? ", passed" : ", " + critique.issues().size() + " issues"));
            if (critique.pass()) {
                break;
            }
        }
        return new Output(draft, critique.pass(), rounds);
    }
}
