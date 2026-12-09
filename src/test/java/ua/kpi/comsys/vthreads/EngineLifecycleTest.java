package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;
import org.junit.jupiter.api.Test;

class EngineLifecycleTest {

    private static final CreditRequest REQUEST = new CreditRequest("0987654321", new BigDecimal("2500.00"), 6);

    private static List<CreditAgency> stubs() {
        return List.of(
                StubCreditAgency.delayed("CreditHistoryBureau", 700, 10),
                StubCreditAgency.delayed("BankInternalScoring", 700, 10),
                StubCreditAgency.delayed("BlacklistRegistry", 700, 10));
    }

    @Test
    void threadPoolEngineShutsDownPoolOnClose() {
        ThreadPoolScoringEngine engine = new ThreadPoolScoringEngine(stubs(), 4);
        ThreadPoolExecutor pool = engine.executor();
        engine.evaluateRequest(REQUEST);

        assertEquals(4, pool.getCorePoolSize());
        assertFalse(pool.isShutdown());
        engine.close();

        assertTrue(pool.isShutdown());
        assertTrue(pool.isTerminated());
    }

    @Test
    void completableFutureEngineShutsDownPoolOnClose() {
        CompletableFutureScoringEngine engine = new CompletableFutureScoringEngine(stubs(), 4);
        ThreadPoolExecutor pool = engine.executor();
        engine.evaluateRequest(REQUEST);

        assertEquals(4, pool.getCorePoolSize());
        assertFalse(pool.isShutdown());
        engine.close();

        assertTrue(pool.isShutdown());
        assertTrue(pool.isTerminated());
    }

    @Test
    void usesDefaultPoolSize() {
        try (ThreadPoolScoringEngine threadPool = new ThreadPoolScoringEngine();
             CompletableFutureScoringEngine completableFuture = new CompletableFutureScoringEngine()) {
            assertEquals(200, ThreadPoolScoringEngine.DEFAULT_POOL_SIZE);
            assertEquals(200, threadPool.executor().getMaximumPoolSize());
            assertEquals(200, completableFuture.executor().getMaximumPoolSize());
        }
    }

    @Test
    void namesPoolThreads() throws Exception {
        try (ThreadPoolScoringEngine threadPool = new ThreadPoolScoringEngine(stubs(), 1);
             CompletableFutureScoringEngine completableFuture = new CompletableFutureScoringEngine(stubs(), 1)) {
            assertEquals("scoring-pool-1", threadPool.executor().submit(() -> Thread.currentThread().getName()).get());
            assertEquals("scoring-cf-1",
                    completableFuture.executor().submit(() -> Thread.currentThread().getName()).get());
        }
    }

    @Test
    void rejectsNonPositivePoolSize() {
        assertThrows(IllegalArgumentException.class, () -> new ThreadPoolScoringEngine(stubs(), 0));
        assertThrows(IllegalArgumentException.class, () -> new CompletableFutureScoringEngine(stubs(), -1));
    }
}
