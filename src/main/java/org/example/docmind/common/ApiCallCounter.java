package org.example.docmind.common;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.DoubleAdder;
import java.util.function.Supplier;

/**
 * Counts model calls, tokens and (paid-tier) cost for one piece of work: one HTTP request (phase 14),
 * or one agent workflow inside it (phase 10).
 *
 * Uses a ScopedValue (Java 25): a value that is visible to all code called inside {@code within(...)}
 * on this thread, without passing it through every method. Scopes can be nested: what a workflow
 * counts is also added to the HTTP request around it. Code that starts new threads must hand the
 * scope on with {@link #inherit}.
 */
public final class ApiCallCounter {

    private static final ScopedValue<Stats> CURRENT = ScopedValue.newInstance();

    private ApiCallCounter() {
    }

    /** Counters for one scope. Every change is also passed to the parent scope. */
    public static final class Stats {
        private final Stats parent;
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicLong tokensIn = new AtomicLong();
        private final AtomicLong tokensOut = new AtomicLong();
        private final DoubleAdder costUsd = new DoubleAdder();
        private final long startNanos = System.nanoTime();

        private Stats(Stats parent) {
            this.parent = parent;
        }

        public static Stats root() {
            return new Stats(null);
        }

        void call() {
            for (Stats s = this; s != null; s = s.parent) {
                s.calls.incrementAndGet();
            }
        }

        void usage(long in, long out, double cost) {
            for (Stats s = this; s != null; s = s.parent) {
                s.tokensIn.addAndGet(in);
                s.tokensOut.addAndGet(out);
                s.costUsd.add(cost);
            }
        }

        public int calls() {
            return calls.get();
        }

        public long tokensIn() {
            return tokensIn.get();
        }

        public long tokensOut() {
            return tokensOut.get();
        }

        public double costUsd() {
            return costUsd.sum();
        }

        public long elapsedMs() {
            return (System.nanoTime() - startNanos) / 1_000_000;
        }
    }

    public record Counted<T>(T value, int calls) {
    }

    /** Run the work in a new scope (nested in the current one, if any) and count the model calls. */
    public static <T> Counted<T> count(Supplier<T> work) {
        var stats = new Stats(CURRENT.isBound() ? CURRENT.get() : null);
        T value = ScopedValue.where(CURRENT, stats).call(work::get);
        return new Counted<>(value, stats.calls());
    }

    /** Run the work with the given stats as the current scope (used by the HTTP filter). */
    public static <T, X extends Throwable> T within(Stats stats, ScopedValue.CallableOp<T, X> work) throws X {
        return ScopedValue.where(CURRENT, stats).call(work);
    }

    /** The stats of the current scope, or null outside any scope. */
    public static Stats current() {
        return CURRENT.isBound() ? CURRENT.get() : null;
    }

    /** Called by the ThrottleAdvisor once per real model call. */
    public static void increment() {
        if (CURRENT.isBound()) {
            CURRENT.get().call();
        }
    }

    /** Called by the UsageAdvisor with the tokens of one model call. */
    public static void addUsage(long tokensIn, long tokensOut, double costUsd) {
        if (CURRENT.isBound()) {
            CURRENT.get().usage(tokensIn, tokensOut, costUsd);
        }
    }

    /** Wrap a task that will run on another thread so it still counts into the same scope. */
    public static <T> Supplier<T> inherit(Supplier<T> task) {
        if (!CURRENT.isBound()) {
            return task;
        }
        Stats stats = CURRENT.get();
        return () -> ScopedValue.where(CURRENT, stats).call(task::get);
    }
}
