package org.example.docmind.agents;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Pattern 1, prompt chaining: a fixed list of steps, each step's output is the next step's input.
 *   summarise -> extract action items (as a record) -> format as a Markdown checklist.
 * Each step has one small job, so each prompt is short and easy to check. Between steps the code can
 * check the result (a "gate"): no action items -> stop early and save the last call.
 */
@Service
public class ChainWorkflow {

    private static final Logger log = LoggerFactory.getLogger(ChainWorkflow.class);

    public record ActionItem(@JsonPropertyDescription("What must be done, as a short imperative sentence") String task,
                             @JsonPropertyDescription("Who must do it, or 'anyone' if the text does not say") String who,
                             @JsonPropertyDescription("When or how often, or 'not stated'") String when) {
    }

    public record ActionItems(List<ActionItem> items) {
    }

    public record Output(String summary, List<ActionItem> actionItems, String checklist) {
    }

    private final Workflows ai;

    public ChainWorkflow(Workflows ai) {
        this.ai = ai;
    }

    public Output run(String text, List<String> steps) {
        String summary = ai.text("You summarise documents in at most 6 short bullet points. Keep every rule, time and number.",
                text, 0.0);
        steps.add("1. summarise: " + summary.length() + " chars");

        var items = ai.entity("""
                        You extract action items: things a person must do, from the summary the user gives you.
                        Only use what the summary says. Return an empty list if there are none.""",
                summary, ActionItems.class);
        List<ActionItem> list = items.items() == null ? List.of() : items.items().stream().limit(15).toList();
        steps.add("2. extract: " + list.size() + " action items");

        if (list.isEmpty()) {                       // gate: nothing to format
            steps.add("3. format: skipped (no action items)");
            return new Output(summary, list, "No action items found.");
        }

        var lines = new ArrayList<String>();
        list.forEach(i -> lines.add("- task: " + i.task() + " | who: " + i.who() + " | when: " + i.when()));
        String checklist = ai.text("""
                        Format the action items as a Markdown checklist grouped under '### <who>' headings.
                        Each line: '- [ ] <task> (<when>)'. Leave out '(not stated)'. Output only the Markdown.""",
                String.join("\n", lines), 0.0);
        steps.add("3. format: checklist");
        log.info("Chain finished: {}", steps);
        return new Output(summary, list, checklist);
    }
}
