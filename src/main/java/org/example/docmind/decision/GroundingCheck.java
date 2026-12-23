package org.example.docmind.decision;

import java.util.List;

/**
 * Phase 16: the result of a grounding check.
 *
 * @param grounded            true if the answer is supported by the document chunks
 * @param groundedProbability how sure the model is that the answer is grounded (0..1)
 * @param confidence          1 (guess) to 5 (fully supported): the level the model favors
 * @param confidenceValue     the expected level as a decimal (3.4 means "between 3 and 4")
 * @param refused             the decision model refused to judge (for example a safety block)
 */
public record GroundingCheck(String question, String answer, List<String> sources, boolean grounded,
                             double groundedProbability, int confidence, double confidenceValue,
                             boolean refused, String model) {
}
