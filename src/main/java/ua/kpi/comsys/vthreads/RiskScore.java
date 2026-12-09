package ua.kpi.comsys.vthreads;

/**
 * A risk assessment returned by a single credit agency.
 *
 * @param agencyName    name of the agency that produced the score
 * @param score         credit score reported by the agency
 * @param isBlacklisted whether the borrower is blacklisted by the agency
 */
public record RiskScore(String agencyName, int score, boolean isBlacklisted) {
}
