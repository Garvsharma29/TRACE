package com.versionx.service;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.LongAdder;

@Component
public class AIUsageTracker {

    private final LongAdder successfulRequests = new LongAdder();
    private final LongAdder promptTokens = new LongAdder();
    private final LongAdder completionTokens = new LongAdder();

    public void record(AIProvider.ChatResult result) {
        successfulRequests.increment();
        promptTokens.add(Math.max(0, result.promptTokens()));
        completionTokens.add(Math.max(0, result.completionTokens()));
    }

    public Usage usage() {
        return new Usage(successfulRequests.sum(), promptTokens.sum(), completionTokens.sum());
    }

    public record Usage(long successfulRequests, long promptTokens, long completionTokens) {
    }
}
