package ua.kpi.comsys.vthreads;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * Validates {@link CreditRequest} instances before they are scored.
 */
public final class CreditRequestValidator {

    /** Minimum allowed requested amount, inclusive. */
    public static final BigDecimal MIN_AMOUNT = new BigDecimal("1000.00");
    /** Maximum allowed requested amount, inclusive. */
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000.00");
    /** Minimum allowed loan term in months, inclusive. */
    public static final int MIN_TERM_MONTHS = 1;
    /** Maximum allowed loan term in months, inclusive. */
    public static final int MAX_TERM_MONTHS = 120;

    private static final Pattern TAX_ID_PATTERN = Pattern.compile("\\d{10}");

    private CreditRequestValidator() {
    }

    /**
     * Checks that the request and all its fields satisfy the business rules.
     *
     * @param request the request to validate
     * @throws IllegalArgumentException with a descriptive message if any rule is violated
     */
    public static void validate(CreditRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request cannot be null");
        }
        String taxId = request.taxId();
        if (taxId == null || !TAX_ID_PATTERN.matcher(taxId).matches()) {
            throw new IllegalArgumentException("taxId must contain exactly 10 digits");
        }
        BigDecimal amount = request.requestedAmount();
        if (amount == null || amount.compareTo(MIN_AMOUNT) < 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("requestedAmount must be between 1000.00 and 1000000.00");
        }
        int term = request.termMonths();
        if (term < MIN_TERM_MONTHS || term > MAX_TERM_MONTHS) {
            throw new IllegalArgumentException("termMonths must be between 1 and 120");
        }
    }
}
