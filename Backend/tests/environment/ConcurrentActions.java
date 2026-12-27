package environment;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Releases callers together, returns results in input order, and propagates failures. */
public final class ConcurrentActions {
    private record Completed<T>(int index, T value) {}

    private ConcurrentActions() {}

    public static <T> List<T> runTogether(List<? extends Callable<T>> actions, Duration timeout)
            throws Exception {
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Timeout must be positive");
        }
        if (actions.isEmpty()) return List.of();
        var executor = Executors.newFixedThreadPool(actions.size());
        var ready = new CountDownLatch(actions.size());
        var start = new CountDownLatch(1);
        var completed = new ExecutorCompletionService<Completed<T>>(executor);
        var futures = new ArrayList<Future<Completed<T>>>();
        long started = System.nanoTime();
        try {
            for (int index = 0; index < actions.size(); index++) {
                int position = index;
                Callable<T> action = actions.get(index);
                futures.add(completed.submit(() -> {
                    ready.countDown();
                    start.await();
                    return new Completed<>(position, action.call());
                }));
            }
            if (!ready.await(remaining(started, timeout), TimeUnit.NANOSECONDS)) {
                throw new TimeoutException("Concurrent callers did not become ready");
            }
            start.countDown();
            var results = new ArrayList<T>(Collections.nCopies(actions.size(), null));
            for (int index = 0; index < actions.size(); index++) {
                var future = completed.poll(remaining(started, timeout), TimeUnit.NANOSECONDS);
                if (future == null) throw new TimeoutException("Concurrent actions exceeded " + timeout);
                var result = future.get();
                results.set(result.index(), result.value());
            }
            return results;
        } finally {
            futures.forEach(future -> future.cancel(true));
            executor.shutdownNow();
            // Actions must honor interruption or use bounded network calls.
        }
    }

    private static long remaining(long started, Duration timeout) throws TimeoutException {
        long remaining = timeout.toNanos() - (System.nanoTime() - started);
        if (remaining <= 0) throw new TimeoutException("Concurrent actions exceeded " + timeout);
        return remaining;
    }
}
