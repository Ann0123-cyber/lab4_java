package ua.kpi.comsys.vthreads;

import java.math.BigDecimal;

/**
 * A borrower's request for credit.
 *
 * @param taxId           borrower's tax identification number (10 digits)
 * @param requestedAmount requested loan amount
 * @param termMonths      loan term in months
 */
public record CreditRequest(String taxId, BigDecimal requestedAmount, int termMonths) {
}
