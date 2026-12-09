package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ScoringEngineTest {

    private static final CreditRequest VALID_REQUEST =
            new CreditRequest("1234567890", new BigDecimal("150000.00"), 36);
    private static final long PARALLEL_DELAY_MS = 300;
    private static final long HANG_MS = 3_000;

    private final List<FinancialScoringEngine> engines = new ArrayList<>();

    static Stream<Arguments> engineFactories() {
        return Stream.of(
                Arguments.of(Named.<Function<List<CreditAgency>, FinancialScoringEngine>>of(
                        "ThreadPool", ThreadPoolScoringEngine::new)),
                Arguments.of(Named.<Function<List<CreditAgency>, FinancialScoringEngine>>of(
                        "CompletableFuture", CompletableFutureScoringEngine::new)),
                Arguments.of(Named.<Function<List<CreditAgency>, FinancialScoringEngine>>of(
                        "VirtualThreads", VirtualThreadScoringEngine::new)));
    }

    static Stream<Arguments> interruptibleEngineFactories() {
        return engineFactories()
                .filter(arguments -> !((Named<?>) arguments.get()[0]).getName().equals("CompletableFuture"));
    }

    @AfterEach
    void closeEngines() throws Exception {
        for (FinancialScoringEngine engine : engines) {
            if (engine instanceof AutoCloseable closeable) {
                closeable.close();
            }
        }
    }

    private FinancialScoringEngine create(Function<List<CreditAgency>, FinancialScoringEngine> factory,
                                          CreditAgency... agencies) {
        FinancialScoringEngine engine = factory.apply(List.of(agencies));
        engines.add(engine);
        return engine;
    }

    private ScoringVerdict evaluateWithScores(Function<List<CreditAgency>, FinancialScoringEngine> factory,
                                              int first, int second, int third) {
        return create(factory,
                StubCreditAgency.scoring("CreditHistoryBureau", first),
                StubCreditAgency.scoring("BankInternalScoring", second),
                StubCreditAgency.scoring("BlacklistRegistry", third))
                .evaluateRequest(VALID_REQUEST);
    }

    private static void assertConservativeRejection(ScoringVerdict verdict) {
        assertNotNull(verdict);
        assertFalse(verdict.approved());
        assertEquals(0, verdict.finalScore());
        assertTrue(verdict.traceId().startsWith("TRACE-FIN-"));
        assertSame(VALID_REQUEST, verdict.request());
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void approvesWhenAverageIsHighEnough(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        ScoringVerdict verdict = evaluateWithScores(factory, 700, 720, 740);

        assertTrue(verdict.approved());
        assertEquals(720, verdict.finalScore());
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void approvesExactlyAtThreshold(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        ScoringVerdict verdict = evaluateWithScores(factory, 640, 650, 660);

        assertTrue(verdict.approved());
        assertEquals(650, verdict.finalScore());
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void rejectsJustBelowThreshold(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        ScoringVerdict verdict = evaluateWithScores(factory, 649, 649, 649);

        assertFalse(verdict.approved());
        assertEquals(649, verdict.finalScore());
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void usesIntegerDivision(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        assertEquals(700, evaluateWithScores(factory, 700, 700, 701).finalScore());
        assertEquals(649, evaluateWithScores(factory, 649, 650, 650).finalScore());
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void rejectsBlacklistedBorrowerFromAnyAgency(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        for (int blacklistingAgency = 0; blacklistingAgency < 3; blacklistingAgency++) {
            CreditAgency[] agencies = {
                StubCreditAgency.scoring("CreditHistoryBureau", 850),
                StubCreditAgency.scoring("BankInternalScoring", 850),
                StubCreditAgency.scoring("BlacklistRegistry", 850)
            };
            agencies[blacklistingAgency] = StubCreditAgency.blacklisting(agencies[blacklistingAgency].name(), 850);

            ScoringVerdict verdict = create(factory, agencies).evaluateRequest(VALID_REQUEST);

            assertFalse(verdict.approved());
            assertEquals(0, verdict.finalScore());
        }
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void rejectsConservativelyWhenAgencyFails(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        ScoringVerdict verdict = create(factory,
                StubCreditAgency.scoring("CreditHistoryBureau", 800),
                StubCreditAgency.failing("BankInternalScoring"),
                StubCreditAgency.scoring("BlacklistRegistry", 800))
                .evaluateRequest(VALID_REQUEST);

        assertConservativeRejection(verdict);
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    @Timeout(value = 2_500, unit = TimeUnit.MILLISECONDS)
    void rejectsConservativelyWhenAgencyTimesOut(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        FinancialScoringEngine engine = create(factory,
                StubCreditAgency.scoring("CreditHistoryBureau", 800),
                StubCreditAgency.scoring("BankInternalScoring", 800),
                StubCreditAgency.delayed("BlacklistRegistry", 800, HANG_MS));

        ScoringVerdict verdict = engine.evaluateRequest(VALID_REQUEST);

        assertConservativeRejection(verdict);
        assertTrue(verdict.processingTimeMs() >= ScoringPolicy.AGENCY_TIMEOUT_MS - 50,
                "verdict returned before the timeout: " + verdict.processingTimeMs() + " ms");
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void producesTraceIdWithUuid(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        String traceId = evaluateWithScores(factory, 700, 700, 700).traceId();

        assertTrue(traceId.startsWith("TRACE-FIN-"));
        String uuid = traceId.substring("TRACE-FIN-".length());
        assertEquals(uuid, UUID.fromString(uuid).toString());
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void keepsOriginalRequestAndProcessingTime(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        ScoringVerdict verdict = evaluateWithScores(factory, 700, 700, 700);

        assertSame(VALID_REQUEST, verdict.request());
        assertTrue(verdict.processingTimeMs() >= 0);
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void queriesAgenciesInParallel(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        FinancialScoringEngine engine = create(factory,
                StubCreditAgency.delayed("CreditHistoryBureau", 700, PARALLEL_DELAY_MS),
                StubCreditAgency.delayed("BankInternalScoring", 700, PARALLEL_DELAY_MS),
                StubCreditAgency.delayed("BlacklistRegistry", 700, PARALLEL_DELAY_MS));

        long start = System.nanoTime();
        ScoringVerdict verdict = engine.evaluateRequest(VALID_REQUEST);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(verdict.approved());
        assertTrue(elapsedMs >= PARALLEL_DELAY_MS, "finished too early: " + elapsedMs + " ms");
        assertTrue(elapsedMs < 2 * PARALLEL_DELAY_MS, "agencies were not queried in parallel: " + elapsedMs + " ms");
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void queriesSimulatedAgenciesInParallel(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        FinancialScoringEngine engine = create(factory, SimulatedCreditAgency.defaultAgencies()
                .toArray(CreditAgency[]::new));

        long start = System.nanoTime();
        ScoringVerdict verdict = engine.evaluateRequest(VALID_REQUEST);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(verdict.processingTimeMs() >= SimulatedCreditAgency.MIN_DELAY_MS);
        assertTrue(elapsedMs < 3 * SimulatedCreditAgency.MIN_DELAY_MS,
                "agencies were not queried in parallel: " + elapsedMs + " ms");
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void rejectsWrongNumberOfAgencies(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        CreditAgency agency = StubCreditAgency.scoring("CreditHistoryBureau", 700);

        assertThrows(IllegalArgumentException.class, () -> factory.apply(List.of(agency, agency)));
        assertThrows(IllegalArgumentException.class, () -> factory.apply(List.of(agency, agency, agency, agency)));
        assertThrows(IllegalArgumentException.class, () -> factory.apply(List.of()));
        assertThrows(IllegalArgumentException.class, () -> factory.apply(null));
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void validatesRequestBeforeCallingAgencies(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        StubCreditAgency first = StubCreditAgency.scoring("CreditHistoryBureau", 700);
        StubCreditAgency second = StubCreditAgency.scoring("BankInternalScoring", 700);
        StubCreditAgency third = StubCreditAgency.scoring("BlacklistRegistry", 700);
        FinancialScoringEngine engine = create(factory, first, second, third);
        BigDecimal amount = new BigDecimal("5000.00");

        assertInvalid(engine, null, "request cannot be null");
        assertInvalid(engine, new CreditRequest("12345 6789", amount, 12), "taxId must contain exactly 10 digits");
        assertInvalid(engine, new CreditRequest("1234567890", new BigDecimal("999.99"), 12),
                "requestedAmount must be between 1000.00 and 1000000.00");
        assertInvalid(engine, new CreditRequest("1234567890", amount, 121), "termMonths must be between 1 and 120");

        assertEquals(0, first.calls() + second.calls() + third.calls());
    }

    @ParameterizedTest
    @MethodSource("interruptibleEngineFactories")
    void reportsInterruptionAndRestoresFlag(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        FinancialScoringEngine engine = create(factory,
                StubCreditAgency.delayed("CreditHistoryBureau", 700, PARALLEL_DELAY_MS),
                StubCreditAgency.delayed("BankInternalScoring", 700, PARALLEL_DELAY_MS),
                StubCreditAgency.delayed("BlacklistRegistry", 700, PARALLEL_DELAY_MS));

        Thread.currentThread().interrupt();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> engine.evaluateRequest(VALID_REQUEST));

        assertEquals("Scoring was interrupted", e.getMessage());
        assertTrue(Thread.interrupted(), "interrupt flag must be restored");
    }

    @ParameterizedTest
    @MethodSource("engineFactories")
    void handlesConcurrentRequests(Function<List<CreditAgency>, FinancialScoringEngine> factory) {
        FinancialScoringEngine engine = create(factory,
                StubCreditAgency.delayed("CreditHistoryBureau", 700, 20),
                StubCreditAgency.delayed("BankInternalScoring", 660, 20),
                StubCreditAgency.delayed("BlacklistRegistry", 650, 20));

        List<ScoringVerdict> verdicts = Stream.generate(() -> VALID_REQUEST).limit(100)
                .parallel()
                .map(engine::evaluateRequest)
                .toList();

        assertEquals(100, verdicts.size());
        assertTrue(verdicts.stream().allMatch(verdict -> verdict.approved() && verdict.finalScore() == 670));
        assertEquals(100, verdicts.stream().map(ScoringVerdict::traceId).distinct().count());
    }

    private static void assertInvalid(FinancialScoringEngine engine, CreditRequest request, String message) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> engine.evaluateRequest(request));
        assertEquals(message, e.getMessage());
    }
}
