package environment;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Bounded polling for externally observable state. Unexpected exceptions propagate. */
public final class Await {
    private Await() {}

    public static void until(String description, Duration timeout, BooleanSupplier condition)
            throws InterruptedException {
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Timeout must be positive");
        }
        long started = System.nanoTime();
        while (!condition.getAsBoolean()) {
            long remaining = timeout.toNanos() - (System.nanoTime() - started);
            if (remaining <= 0) {
                throw new AssertionError("Timed out after " + timeout + " waiting for " + description);
            }
            TimeUnit.NANOSECONDS.sleep(Math.min(remaining, Duration.ofMillis(25).toNanos()));
        }
    }
}
