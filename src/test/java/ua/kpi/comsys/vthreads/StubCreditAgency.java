package ua.kpi.comsys.vthreads;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fast, deterministic credit agency for tests: fixed score, optional delay or failure,
 * and a counter of calls.
 */
final class StubCreditAgency implements CreditAgency {

    private final String name;
    private final int score;
    private final boolean blacklisted;
    private final long delayMs;
    private final boolean failing;
    private final AtomicInteger calls = new AtomicInteger();

    private StubCreditAgency(String name, int score, boolean blacklisted, long delayMs, boolean failing) {
        this.name = name;
        this.score = score;
        this.blacklisted = blacklisted;
        this.delayMs = delayMs;
        this.failing = failing;
    }

    static StubCreditAgency scoring(String name, int score) {
        return new StubCreditAgency(name, score, false, 0, false);
    }

    static StubCreditAgency blacklisting(String name, int score) {
        return new StubCreditAgency(name, score, true, 0, false);
    }

    static StubCreditAgency delayed(String name, int score, long delayMs) {
        return new StubCreditAgency(name, score, false, delayMs, false);
    }

    static StubCreditAgency failing(String name) {
        return new StubCreditAgency(name, 0, false, 0, true);
    }

    int calls() {
        return calls.get();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public RiskScore assess(CreditRequest request) {
        calls.incrementAndGet();
        if (failing) {
            throw new RuntimeException("agency " + name + " is unavailable");
        }
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Scoring was interrupted", e);
            }
        }
        return new RiskScore(name, score, blacklisted);
    }
}
