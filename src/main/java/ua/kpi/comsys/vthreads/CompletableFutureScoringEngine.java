package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Scoring engine that composes agency calls with {@link CompletableFuture} on a dedicated pool
 * of platform threads (never the common fork-join pool, which blocking calls would exhaust).
 *
 * <p>The whole pipeline is non-blocking; only {@link #evaluateRequest(CreditRequest)} itself waits
 * for the result with {@code join()}, as required by the synchronous interface. As in
 * {@link ThreadPoolScoringEngine}, the per-call timeout starts when a pool thread starts the call.
 * Note that cancelling a {@code CompletableFuture} cannot interrupt a call that is already running:
 * it only completes the future and prevents queued calls from starting.
 */
public final class CompletableFutureScoringEngine implements FinancialScoringEngine, AutoCloseable {

    /** Default number of platform threads in the pool, the same as for {@link ThreadPoolScoringEngine}. */
    public static final int DEFAULT_POOL_SIZE = ThreadPoolScoringEngine.DEFAULT_POOL_SIZE;

    private final List<CreditAgency> agencies;
    private final ThreadPoolExecutor executor;

    /** Creates an engine with the default simulated agencies and {@value #DEFAULT_POOL_SIZE} threads. */
    public CompletableFutureScoringEngine() {
        this(SimulatedCreditAgency.defaultAgencies(), DEFAULT_POOL_SIZE);
    }

    /**
     * Creates an engine with the default simulated agencies.
     *
     * @param poolSize number of platform threads in the pool
     */
    public CompletableFutureScoringEngine(int poolSize) {
        this(SimulatedCreditAgency.defaultAgencies(), poolSize);
    }

    /**
     * Creates an engine with {@value #DEFAULT_POOL_SIZE} threads.
     *
     * @param agencies exactly three credit agencies
     */
    public CompletableFutureScoringEngine(List<CreditAgency> agencies) {
        this(agencies, DEFAULT_POOL_SIZE);
    }

    /**
     * Creates an engine.
     *
     * @param agencies exactly three credit agencies
     * @param poolSize number of platform threads in the pool
     * @throws IllegalArgumentException if the agency count is not three or the pool size is not positive
     */
    public CompletableFutureScoringEngine(List<CreditAgency> agencies, int poolSize) {
        this.agencies = ScoringPolicy.requireAgencies(agencies);
        this.executor = ThreadPoolScoringEngine.newFixedPool(poolSize, "scoring-cf-");
    }

    @Override
    public ScoringVerdict evaluateRequest(CreditRequest request) {
        long startNanos = System.nanoTime();
        CreditRequestValidator.validate(request);

        List<CompletableFuture<RiskScore>> calls = agencies.stream()
                .map(agency -> callWithTimeout(agency, request))
                .toList();
        calls.forEach(call -> call.whenComplete((score, failure) -> {
            if (failure != null) {
                cancelAll(calls);
            }
        }));

        return CompletableFuture.allOf(calls.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> ScoringPolicy.verdict(
                        request, calls.stream().map(CompletableFuture::join).toList(), startNanos))
                .exceptionally(failure -> ScoringPolicy.conservativeRejection(request, startNanos))
                .join();
    }

    /** Stops accepting requests and waits for running agency calls to finish. */
    @Override
    public void close() {
        ThreadPoolScoringEngine.shutdownGracefully(executor);
    }

    ThreadPoolExecutor executor() {
        return executor;
    }

    private CompletableFuture<RiskScore> callWithTimeout(CreditAgency agency, CreditRequest request) {
        CompletableFuture<Void> callStart = new CompletableFuture<>();
        CompletableFuture<RiskScore> call = CompletableFuture.supplyAsync(() -> {
            callStart.complete(null);
            return agency.assess(request);
        }, executor);
        callStart.thenRun(() -> call.orTimeout(ScoringPolicy.AGENCY_TIMEOUT_MS, TimeUnit.MILLISECONDS));
        return call;
    }

    private static void cancelAll(List<CompletableFuture<RiskScore>> calls) {
        calls.forEach(call -> call.cancel(true));
    }
}
