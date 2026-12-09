package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ScoringPolicyTest {

    private static List<RiskScore> scores(int first, int second, int third) {
        return List.of(
                new RiskScore("CreditHistoryBureau", first, false),
                new RiskScore("BankInternalScoring", second, false),
                new RiskScore("BlacklistRegistry", third, false));
    }

    @Test
    void averagesScoresWithIntegerDivision() {
        assertEquals(700, ScoringPolicy.finalScore(scores(700, 700, 701)));
        assertEquals(700, ScoringPolicy.finalScore(scores(700, 700, 702)));
        assertEquals(701, ScoringPolicy.finalScore(scores(700, 700, 703)));
    }

    @Test
    void zeroesScoreForBlacklistedBorrower() {
        List<RiskScore> blacklisted = List.of(
                new RiskScore("CreditHistoryBureau", 850, false),
                new RiskScore("BankInternalScoring", 850, false),
                new RiskScore("BlacklistRegistry", 850, true));

        assertEquals(0, ScoringPolicy.finalScore(blacklisted));
    }

    @Test
    void approvesFromThresholdInclusive() {
        assertTrue(ScoringPolicy.isApproved(650));
        assertTrue(ScoringPolicy.isApproved(850));
        assertFalse(ScoringPolicy.isApproved(649));
        assertFalse(ScoringPolicy.isApproved(0));
    }
}
