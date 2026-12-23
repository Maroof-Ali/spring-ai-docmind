package org.example.docmind.tools;

import java.util.List;

/**
 * Result of a tool chat. Either a final answer, or a pause because a tool needs approval.
 *
 * @param status         ANSWERED or CONFIRMATION_REQUIRED
 * @param answer         the final answer (when ANSWERED)
 * @param approvalId     send this to /api/tools/approvals/{id} (when CONFIRMATION_REQUIRED)
 * @param pendingCalls   the tool calls waiting for a decision: name and arguments
 * @param toolsUsed      names of the tools that ran, in order
 * @param modelCalls     how many times the model was called for this request
 */
public record ToolChatResult(Status status, String answer, String approvalId,
                             List<PendingCall> pendingCalls, List<String> toolsUsed, int modelCalls) {

    public enum Status { ANSWERED, CONFIRMATION_REQUIRED }

    public record PendingCall(String tool, String arguments) {
    }
}
