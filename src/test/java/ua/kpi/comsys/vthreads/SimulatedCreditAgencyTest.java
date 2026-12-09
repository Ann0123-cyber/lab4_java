package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SimulatedCreditAgencyTest {

    private static final CreditRequest REQUEST = new CreditRequest("1234567890", new BigDecimal("10000.00"), 12);
    private static final int RUNS = 20;
    private static final long SLEEP_TOLERANCE_MS = 150;

    /** Result of one timed call made on a separate virtual thread. */
    private record TimedScore(RiskScore score, long elapsedMs) {
    }

    private static List<TimedScore> assessConcurrently(CreditAgency agency) throws Exception {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<TimedScore>> futures = new ArrayList<>();
            for (int i = 0; i < RUNS; i++) {
                futures.add(executor.submit(() -> {
                    long start = System.nanoTime();
                    RiskScore score = agency.assess(REQUEST);
                    return new TimedScore(score, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
                }));
            }
            List<TimedScore> results = new ArrayList<>();
            for (Future<TimedScore> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"CreditHistoryBureau", "BankInternalScoring", "BlacklistRegistry"})
    @Timeout(5)
    void producesScoresAndDelaysWithinRanges(String name) throws Exception {
        for (TimedScore result : assessConcurrently(new SimulatedCreditAgency(name))) {
            assertEquals(name, result.score().agencyName());
            assertTrue(result.score().score() >= 300 && result.score().score() <= 850,
                    "score out of range: " + result.score().score());
            assertTrue(result.elapsedMs() >= 300 && result.elapsedMs() <= 700 + SLEEP_TOLERANCE_MS,
                    "delay out of range: " + result.elapsedMs() + " ms");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"CreditHistoryBureau", "BankInternalScoring"})
    @Timeout(5)
    void neverBlacklistsOutsideBlacklistRegistry(String name) throws Exception {
        for (TimedScore result : assessConcurrently(new SimulatedCreditAgency(name))) {
            assertFalse(result.score().isBlacklisted());
        }
    }

    @Test
    void createsDefaultAgenciesWithRequiredNames() {
        List<String> names = SimulatedCreditAgency.defaultAgencies().stream().map(CreditAgency::name).toList();

        assertEquals(List.of("CreditHistoryBureau", "BankInternalScoring", "BlacklistRegistry"), names);
    }

    @Test
    @Timeout(2)
    void reportsInterruptionAndRestoresFlag() throws Exception {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Boolean> interruptedFlag = executor.submit(() -> {
                Thread.currentThread().interrupt();
                IllegalStateException e = assertThrows(IllegalStateException.class,
                        () -> new SimulatedCreditAgency("CreditHistoryBureau").assess(REQUEST));
                assertEquals("Scoring was interrupted", e.getMessage());
                return Thread.currentThread().isInterrupted();
            });
            assertTrue(getUnwrapped(interruptedFlag));
        }
    }

    private static boolean getUnwrapped(Future<Boolean> future) throws Exception {
        try {
            return future.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw e;
        }
    }
}
