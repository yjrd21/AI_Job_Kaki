package scripts.harness;

import environment.Await;
import environment.ConcurrentActions;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConcurrentActionsTest {
    @Test
    void actionsOverlapAndResultsKeepInputOrder() throws Exception {
        var entered = new CountDownLatch(2);
        Callable<Integer> first = () -> {
            entered.countDown();
            assertTrue(entered.await(2, TimeUnit.SECONDS), "Both actions must execute concurrently");
            return 1;
        };
        Callable<Integer> second = () -> {
            entered.countDown();
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            return 2;
        };
        assertEquals(List.of(1, 2), ConcurrentActions.runTogether(List.of(first, second), Duration.ofSeconds(3)));
    }

    @Test
    void propagatesActionFailure() {
        var failure = assertThrows(ExecutionException.class, () -> ConcurrentActions.runTogether(
                List.of(() -> { throw new IllegalStateException("action failed"); }), Duration.ofSeconds(2)));
        assertEquals("action failed", failure.getCause().getMessage());
    }

    @Test
    void laterFailureIsReportedWhileAnEarlierActionIsBlocked() {
        Callable<Integer> blocked = () -> {
            new CountDownLatch(1).await();
            return 1;
        };
        Callable<Integer> failed = () -> { throw new IllegalStateException("second action failed"); };
        var failure = assertThrows(ExecutionException.class, () -> ConcurrentActions.runTogether(
                List.of(blocked, failed), Duration.ofSeconds(2)));
        assertEquals("second action failed", failure.getCause().getMessage());
    }

    @Test
    void timeoutInterruptsAnActiveAction() throws Exception {
        var interrupted = new CountDownLatch(1);
        assertThrows(TimeoutException.class, () -> ConcurrentActions.runTogether(List.of(() -> {
            try {
                new CountDownLatch(1).await();
                return null;
            } catch (InterruptedException failure) {
                interrupted.countDown();
                throw failure;
            }
        }), Duration.ofMillis(300)));
        assertTrue(interrupted.await(2, TimeUnit.SECONDS), "Timed-out action must be interrupted");
    }

    @Test
    void pollingTimesOutAndPreservesUnexpectedFailures() {
        assertThrows(AssertionError.class,
                () -> Await.until("never ready", Duration.ofMillis(30), () -> false));
        assertThrows(IllegalStateException.class,
                () -> Await.until("broken probe", Duration.ofSeconds(1), () -> {
                    throw new IllegalStateException("probe failed");
                }));
    }
}
