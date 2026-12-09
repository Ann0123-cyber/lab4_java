package ua.kpi.comsys.vthreads;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A credit agency that imitates a slow remote service: it blocks for a random delay
 * and then returns a random risk score.
 */
public final class SimulatedCreditAgency implements CreditAgency {

    /** Name of the credit history bureau. */
    public static final String CREDIT_HISTORY_BUREAU = "CreditHistoryBureau";
    /** Name of the bank's internal scoring service. */
    public static final String BANK_INTERNAL_SCORING = "BankInternalScoring";
    /** Name of the blacklist registry, the only agency that may blacklist a borrower. */
    public static final String BLACKLIST_REGISTRY = "BlacklistRegistry";

    /** Minimum simulated response delay in milliseconds, inclusive. */
    public static final int MIN_DELAY_MS = 300;
    /** Maximum simulated response delay in milliseconds, inclusive. */
    public static final int MAX_DELAY_MS = 700;
    /** Minimum generated score, inclusive. */
    public static final int MIN_SCORE = 300;
    /** Maximum generated score, inclusive. */
    public static final int MAX_SCORE = 850;
    /** Probability that the blacklist registry reports a borrower as blacklisted. */
    public static final double BLACKLIST_PROBABILITY = 0.05;

    private final String name;
    private final double blacklistProbability;

    /**
     * Creates a simulated agency. Only {@value #BLACKLIST_REGISTRY} can blacklist borrowers.
     *
     * @param name the agency name
     */
    public SimulatedCreditAgency(String name) {
        this.name = Objects.requireNonNull(name, "name cannot be null");
        this.blacklistProbability = BLACKLIST_REGISTRY.equals(name) ? BLACKLIST_PROBABILITY : 0.0;
    }

    /**
     * Creates the three agencies used by the scoring engines by default.
     *
     * @return an immutable list of the three simulated agencies
     */
    public static List<CreditAgency> defaultAgencies() {
        return List.of(
                new SimulatedCreditAgency(CREDIT_HISTORY_BUREAU),
                new SimulatedCreditAgency(BANK_INTERNAL_SCORING),
                new SimulatedCreditAgency(BLACKLIST_REGISTRY));
    }

    @Override
    public String name() {
        return name;
    }

    /**
     * Sleeps for {@value #MIN_DELAY_MS}-{@value #MAX_DELAY_MS} ms and returns a random score.
     *
     * @throws IllegalStateException if the thread is interrupted while sleeping
     */
    @Override
    public RiskScore assess(CreditRequest request) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        try {
            Thread.sleep(random.nextLong(MIN_DELAY_MS, MAX_DELAY_MS + 1L));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Scoring was interrupted", e);
        }
        int score = random.nextInt(MIN_SCORE, MAX_SCORE + 1);
        boolean blacklisted = random.nextDouble() < blacklistProbability;
        return new RiskScore(name, score, blacklisted);
    }
}
