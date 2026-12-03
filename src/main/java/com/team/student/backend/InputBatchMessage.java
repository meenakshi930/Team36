package com.team.student.backend;

import jakarta.validation.constraints.PositiveOrZero;

public record InputBatchMessage(
    String username,
    @PositiveOrZero int batchStartOffset,
    @PositiveOrZero int deleteCount,
    String text,
    @PositiveOrZero long clientSequence,
    boolean finished
) {
    public InputBatchMessage(String username, int batchStartOffset, String text, long clientSequence, boolean finished) {
        this(username, batchStartOffset, 0, text, clientSequence, finished);
    }
}
