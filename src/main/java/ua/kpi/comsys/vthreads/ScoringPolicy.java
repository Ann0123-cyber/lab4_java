package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Business rules shared by all scoring engines: agency set requirements, score aggregation,
 * stop factors and verdict construction.
 */
public final class ScoringPolicy {

    /** Number of credit agencies every engine must query. */
    public static final int REQUIRED_AGENCY_COUNT = 3;
    /** Minimum final score for an approval, inclusive. */
    public static final int APPROVAL_THRESHOLD = 650;
    /** Final score reported when a request is rejected because of a stop factor or a failure. */
    public static final int REJECTED_SCORE = 0;
    /** Maximum time a single agency call may take, in milliseconds. */
    public static final long AGENCY_TIMEOUT_MS = 2_000;
    /** Prefix of every verdict trace identifier. */
    public static final String TRACE_ID_PREFIX = "TRACE-FIN-";

    private ScoringPolicy() {
    }

    /**
     * Checks that exactly {@value #REQUIRED_AGENCY_COUNT} agencies are supplied.
     *
     * @param agencies the agencies to check
     * @return an immutable copy of the agencies
     * @throws IllegalArgumentException if the list is {@code null} or has a different size
     */
    public static List<CreditAgency> requireAgencies(List<CreditAgency> agencies) {
        if (agencies == null || agencies.size() != REQUIRED_AGENCY_COUNT) {
            throw new IllegalArgumentException(
                    "exactly " + REQUIRED_AGENCY_COUNT + " credit agencies are required");
        }
        return List.copyOf(agencies);
    }

    /**
     * Averages the scores using integer division; returns {@value #REJECTED_SCORE} if any
     * agency blacklisted the borrower.
     *
     * @param scores the scores returned by the agencies
     * @return the final score
     */
    public static int finalScore(List<RiskScore> scores) {
        if (scores.stream().anyMatch(RiskScore::isBlacklisted)) {
            return REJECTED_SCORE;
        }
        int sum = scores.stream().mapToInt(RiskScore::score).sum();
        return sum / scores.size();
    }

    /**
     * Decides whether a final score is high enough for an approval.
     *
     * @param finalScore the aggregated score
     * @return {@code true} if the score reaches {@value #APPROVAL_THRESHOLD}
     */
    public static boolean isApproved(int finalScore) {
        return finalScore >= APPROVAL_THRESHOLD;
    }

    /**
     * Builds the verdict from the agencies' scores.
     *
     * @param request    the original request
     * @param scores     the scores returned by all agencies
     * @param startNanos {@link System#nanoTime()} taken when evaluation started
     * @return the verdict
     */
    public static ScoringVerdict verdict(CreditRequest request, List<RiskScore> scores, long startNanos) {
        int finalScore = finalScore(scores);
        return newVerdict(request, finalScore, isApproved(finalScore), startNanos);
    }

    /**
     * Builds a conservative rejection used when an agency failed or timed out.
     *
     * @param request    the original request
     * @param startNanos {@link System#nanoTime()} taken when evaluation started
     * @return a rejected verdict with a final score of {@value #REJECTED_SCORE}
     */
    public static ScoringVerdict conservativeRejection(CreditRequest request, long startNanos) {
        return newVerdict(request, REJECTED_SCORE, false, startNanos);
    }

    private static ScoringVerdict newVerdict(CreditRequest request, int finalScore, boolean approved,
                                             long startNanos) {
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        return new ScoringVerdict(TRACE_ID_PREFIX + UUID.randomUUID(), request, finalScore, approved, elapsedMs);
    }
}
