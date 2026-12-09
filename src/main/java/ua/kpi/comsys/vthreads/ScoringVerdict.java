package ua.kpi.comsys.vthreads;

/**
 * The final decision for a credit request.
 *
 * @param traceId          unique identifier of the scoring run
 * @param request          the original credit request
 * @param finalScore       aggregated score, or {@code 0} on a stop factor
 * @param approved         whether the credit is approved
 * @param processingTimeMs time spent producing the verdict, in milliseconds
 */
public record ScoringVerdict(String traceId, CreditRequest request, int finalScore,
                             boolean approved, long processingTimeMs) {
}
