package ua.kpi.comsys.vthreads;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Scoring engine backed by a fixed {@link ThreadPoolExecutor} of platform threads.
 *
 * <p>Each agency call is submitted as a separate task and awaited with {@link Future#get(long, TimeUnit)}.
 * The {@value ScoringPolicy#AGENCY_TIMEOUT_MS} ms timeout is counted from the moment a pool thread
 * actually starts the call, so time spent waiting in the queue of a saturated pool is not
 * treated as an agency failure.
 */
public final class ThreadPoolScoringEngine implements FinancialScoringEngine, AutoCloseable {

    /** Default number of platform threads in the pool. */
    public static final int DEFAULT_POOL_SIZE = 200;

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5;

    private final List<CreditAgency> agencies;
    private final ThreadPoolExecutor executor;

    /** Creates an engine with the default simulated agencies and {@value #DEFAULT_POOL_SIZE} threads. */
    public ThreadPoolScoringEngine() {
        this(SimulatedCreditAgency.defaultAgencies(), DEFAULT_POOL_SIZE);
    }

    /**
     * Creates an engine with the default simulated agencies.
     *
     * @param poolSize number of platform threads in the pool
     */
    public ThreadPoolScoringEngine(int poolSize) {
        this(SimulatedCreditAgency.defaultAgencies(), poolSize);
    }

    /**
     * Creates an engine with {@value #DEFAULT_POOL_SIZE} threads.
     *
     * @param agencies exactly three credit agencies
     */
    public ThreadPoolScoringEngine(List<CreditAgency> agencies) {
        this(agencies, DEFAULT_POOL_SIZE);
    }

    /**
     * Creates an engine.
     *
     * @param agencies exactly three credit agencies
     * @param poolSize number of platform threads in the pool
     * @throws IllegalArgumentException if the agency count is not three or the pool size is not positive
     */
    public ThreadPoolScoringEngine(List<CreditAgency> agencies, int poolSize) {
        this.agencies = ScoringPolicy.requireAgencies(agencies);
        this.executor = newFixedPool(poolSize, "scoring-pool-");
    }

    @Override
    public ScoringVerdict evaluateRequest(CreditRequest request) {
        long startNanos = System.nanoTime();
        CreditRequestValidator.validate(request);

        List<CompletableFuture<Long>> callStarts = new ArrayList<>(agencies.size());
        List<Future<RiskScore>> calls = new ArrayList<>(agencies.size());
        for (CreditAgency agency : agencies) {
            CompletableFuture<Long> callStart = new CompletableFuture<>();
            callStarts.add(callStart);
            calls.add(executor.submit(() -> {
                callStart.complete(System.nanoTime());
                return agency.assess(request);
            }));
        }

        try {
            List<RiskScore> scores = new ArrayList<>(calls.size());
            for (int i = 0; i < calls.size(); i++) {
                long deadline = callStarts.get(i).get() + TimeUnit.MILLISECONDS.toNanos(ScoringPolicy.AGENCY_TIMEOUT_MS);
                scores.add(calls.get(i).get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS));
            }
            return ScoringPolicy.verdict(request, scores, startNanos);
        } catch (ExecutionException | TimeoutException e) {
            cancelAll(calls);
            return ScoringPolicy.conservativeRejection(request, startNanos);
        } catch (InterruptedException e) {
            cancelAll(calls);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Scoring was interrupted", e);
        }
    }

    /** Stops accepting requests and waits for running agency calls to finish. */
    @Override
    public void close() {
        shutdownGracefully(executor);
    }

    ThreadPoolExecutor executor() {
        return executor;
    }

    /**
     * Creates a fixed-size pool of named platform threads with an unbounded queue.
     *
     * @param poolSize   number of threads
     * @param namePrefix thread name prefix; threads are numbered from 1
     * @return the new pool
     */
    static ThreadPoolExecutor newFixedPool(int poolSize, String namePrefix) {
        if (poolSize <= 0) {
            throw new IllegalArgumentException("poolSize must be positive");
        }
        return new ThreadPoolExecutor(poolSize, poolSize, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), Thread.ofPlatform().name(namePrefix, 1).factory());
    }

    /**
     * Shuts the pool down, waits for running tasks and interrupts them if they take too long.
     *
     * @param pool the pool to shut down
     */
    static void shutdownGracefully(ExecutorService pool) {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                pool.shutdownNow();
                pool.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static void cancelAll(List<? extends Future<?>> futures) {
        futures.forEach(future -> future.cancel(true));
    }
}
