package org.example.docmind.common;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Counts model calls for one piece of work, e.g. one agent workflow request.
 *
 * Uses a ScopedValue (Java 25): a value that is visible to all code called inside
 * {@code count(...)} on this thread, without passing it through every method. Code that starts
 * new threads (the parallel workflows) must hand the counter on with {@link #inherit}.
 */
public final class ApiCallCounter {

    private static final ScopedValue<AtomicInteger> CALLS = ScopedValue.newInstance();

    private ApiCallCounter() {
    }

    public record Counted<T>(T value, int calls) {
    }

    /** Run the work and count the model calls made inside it. */
    public static <T> Counted<T> count(Supplier<T> work) {
        var calls = new AtomicInteger();
        T value = ScopedValue.where(CALLS, calls).call(work::get);
        return new Counted<>(value, calls.get());
    }

    /** Called by the ThrottleAdvisor once per real model call. */
    public static void increment() {
        if (CALLS.isBound()) {
            CALLS.get().incrementAndGet();
        }
    }

    /** Wrap a task that will run on another thread so it still counts into the same counter. */
    public static <T> Supplier<T> inherit(Supplier<T> task) {
        if (!CALLS.isBound()) {
            return task;
        }
        AtomicInteger calls = CALLS.get();
        return () -> ScopedValue.where(CALLS, calls).call(task::get);
    }
}
