package ua.kpi.comsys.vthreads;

/**
 * A single credit agency that assesses the risk of a borrower.
 */
public interface CreditAgency {

    /**
     * Returns the agency name reported in {@link RiskScore#agencyName()}.
     *
     * @return the agency name
     */
    String name();

    /**
     * Assesses the borrower. Implementations may block while performing I/O.
     *
     * @param request a validated credit request
     * @return the agency's risk score
     */
    RiskScore assess(CreditRequest request);
}
