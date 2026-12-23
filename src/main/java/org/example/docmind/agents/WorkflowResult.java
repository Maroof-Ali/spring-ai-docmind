package org.example.docmind.agents;

import java.util.List;

/**
 * What every workflow endpoint returns.
 *
 * @param result     the final output
 * @param steps      what happened, in order (for learning: you can see each call)
 * @param apiCalls   how many model calls this request made
 * @param durationMs total time
 */
public record WorkflowResult<T>(T result, List<String> steps, int apiCalls, long durationMs) {
}
