package ua.kpi.comsys.vthreads;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Scoring engine that runs every agency call in its own virtual thread.
 *
 * <p>A new virtual-thread-per-task executor is created for each request and closed before the
 * method returns, so no threads can outlive a request and the engine needs no explicit shutdown.
 * Virtual threads start immediately, so the per-call timeout is counted from submission.
 */
public final class VirtualThreadScoringEngine implements FinancialScoringEngine {

    private static final long AGENCY_TIMEOUT_NANOS =
            TimeUnit.MILLISECONDS.toNanos(ScoringPolicy.AGENCY_TIMEOUT_MS);

    private final List<CreditAgency> agencies;

    /** Creates an engine with the default simulated agencies. */
    public VirtualThreadScoringEngine() {
        this(SimulatedCreditAgency.defaultAgencies());
    }

    /**
     * Creates an engine.
     *
     * @param agencies exactly three credit agencies
     * @throws IllegalArgumentException if the agency count is not three
     */
    public VirtualThreadScoringEngine(List<CreditAgency> agencies) {
        this.agencies = ScoringPolicy.requireAgencies(agencies);
    }

    @Override
    public ScoringVerdict evaluateRequest(CreditRequest request) {
        long startNanos = System.nanoTime();
        CreditRequestValidator.validate(request);

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<RiskScore>> calls = new ArrayList<>(agencies.size());
            for (CreditAgency agency : agencies) {
                calls.add(executor.submit(() -> agency.assess(request)));
            }
            long deadline = System.nanoTime() + AGENCY_TIMEOUT_NANOS;
            // Unfinished calls are cancelled inside the try block: the executor's close() waits for them.
            try {
                List<RiskScore> scores = new ArrayList<>(calls.size());
                for (Future<RiskScore> call : calls) {
                    scores.add(call.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS));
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
    }

    private static void cancelAll(List<Future<RiskScore>> calls) {
        calls.forEach(call -> call.cancel(true));
    }
}
