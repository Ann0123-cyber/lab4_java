package ua.kpi.comsys.vthreads;

/**
 * Evaluates credit requests by querying several credit agencies in parallel.
 */
public interface FinancialScoringEngine {

    /**
     * Validates the request, queries all credit agencies concurrently and builds a verdict.
     *
     * @param request the credit request to evaluate
     * @return the scoring verdict
     * @throws IllegalArgumentException if the request is invalid
     * @throws IllegalStateException    if the calling thread is interrupted while waiting
     */
    ScoringVerdict evaluateRequest(CreditRequest request);
}
