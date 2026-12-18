package com.example.hisabx.model;

import java.time.LocalDate;

/** An entry in the fixed asset register. */
public record FixedAsset(long id, String code, String name, String category,
                         long accountId, long accumAccountId, long expenseAccountId,
                         LocalDate acquisitionDate, double cost, double salvage,
                         double usefulLifeYears, double ratePercent, String method,
                         String status, LocalDate disposalDate, double disposalProceeds,
                         String notes) {

    public static final String STRAIGHT_LINE = "STRAIGHT_LINE";
    public static final String REDUCING_BALANCE = "REDUCING_BALANCE";
    public static final String ACTIVE = "ACTIVE";
    public static final String DISPOSED = "DISPOSED";

    public boolean straightLine() {
        return !REDUCING_BALANCE.equals(method);
    }

    public boolean disposed() {
        return DISPOSED.equals(status);
    }

    public String methodLabel() {
        return straightLine() ? "Straight Line" : "Reducing Balance";
    }
}
