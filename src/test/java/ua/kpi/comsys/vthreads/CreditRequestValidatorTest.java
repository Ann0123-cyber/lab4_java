package ua.kpi.comsys.vthreads;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class CreditRequestValidatorTest {

    private static final String VALID_TAX_ID = "1234567890";
    private static final BigDecimal VALID_AMOUNT = new BigDecimal("50000.00");
    private static final int VALID_TERM = 24;

    private static void assertInvalid(CreditRequest request, String expectedMessage) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> CreditRequestValidator.validate(request));
        assertEquals(expectedMessage, e.getMessage());
    }

    @Test
    void acceptsValidRequest() {
        assertDoesNotThrow(() -> CreditRequestValidator.validate(
                new CreditRequest(VALID_TAX_ID, VALID_AMOUNT, VALID_TERM)));
    }

    @Test
    void rejectsNullRequest() {
        assertInvalid(null, "request cannot be null");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"123456789", "12345678901", "12345abcde", "          ", "12345 6789",
        " 1234567890", "", "١٢٣٤٥٦٧٨٩٠"})
    void rejectsInvalidTaxId(String taxId) {
        assertInvalid(new CreditRequest(taxId, VALID_AMOUNT, VALID_TERM), "taxId must contain exactly 10 digits");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"999.99", "1000000.01", "-5000.00", "0"})
    void rejectsAmountOutOfRange(String amount) {
        BigDecimal value = amount == null ? null : new BigDecimal(amount);
        assertInvalid(new CreditRequest(VALID_TAX_ID, value, VALID_TERM),
                "requestedAmount must be between 1000.00 and 1000000.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000.00", "1000", "1000000.00", "1000000", "500000.50"})
    void acceptsAmountWithinInclusiveBounds(String amount) {
        assertDoesNotThrow(() -> CreditRequestValidator.validate(
                new CreditRequest(VALID_TAX_ID, new BigDecimal(amount), VALID_TERM)));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 121, -1, Integer.MIN_VALUE})
    void rejectsTermOutOfRange(int term) {
        assertInvalid(new CreditRequest(VALID_TAX_ID, VALID_AMOUNT, term), "termMonths must be between 1 and 120");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 120})
    void acceptsTermBounds(int term) {
        assertDoesNotThrow(() -> CreditRequestValidator.validate(
                new CreditRequest(VALID_TAX_ID, VALID_AMOUNT, term)));
    }
}
