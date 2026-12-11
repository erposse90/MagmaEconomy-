package io.github.erposse90.magmaeconomy;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money maths shared by commands, bank and loans. Pure functions, kept
 * separate so they can be unit-tested without a running server.
 */
public final class Amounts {

    /** Hard cap so no single operation can overflow balances. */
    public static final double MAX_AMOUNT = 1_000_000_000.0D;

    private Amounts() {
    }

    /** Parses a strictly positive, finite, capped amount, or returns null. */
    public static Double parsePositive(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            double amount = Double.parseDouble(raw.trim().replace(',', '.'));
            return isValid(amount) ? round2(amount) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static boolean isValid(double amount) {
        return amount > 0 && !Double.isNaN(amount) && !Double.isInfinite(amount)
                && amount <= MAX_AMOUNT;
    }

    /** Rounds to cents, half-up. */
    public static double round2(double amount) {
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * Total to repay for a loan: principal plus a flat interest percentage,
     * applied once when the loan is taken (transparent, no compounding,
     * no daily accrual). Example: 1000 at 10% -> repay 1100.
     */
    public static double loanTotal(double principal, double interestPercent) {
        if (!isValid(principal) || interestPercent < 0
                || Double.isNaN(interestPercent) || Double.isInfinite(interestPercent)) {
            return -1;
        }
        return round2(principal * (1.0D + interestPercent / 100.0D));
    }

    /** Interest part of a loan, for display. */
    public static double loanInterest(double principal, double interestPercent) {
        double total = loanTotal(principal, interestPercent);
        return total < 0 ? -1 : round2(total - principal);
    }

    /** Short display format: 1000 -> "1000", 10.50 -> "10.5". */
    public static String format(double amount) {
        double rounded = round2(amount);
        if (rounded == Math.floor(rounded)) {
            return String.valueOf((long) rounded);
        }
        return String.valueOf(rounded);
    }
}
