package com.example.hisabx.model;

/** A chart-of-accounts ledger account. */
public record Account(long id, String code, String name, String type, String group,
                      boolean cash, boolean system, boolean active) {

    public static final String ASSET = "ASSET";
    public static final String LIABILITY = "LIABILITY";
    public static final String EQUITY = "EQUITY";
    public static final String INCOME = "INCOME";
    public static final String EXPENSE = "EXPENSE";

    public String label() {
        return code + " - " + name;
    }

    public boolean debitNormal() {
        return ASSET.equals(type) || EXPENSE.equals(type);
    }

    public String typeLabel() {
        return switch (type) {
            case ASSET -> "Asset";
            case LIABILITY -> "Liability";
            case EQUITY -> "Equity";
            case INCOME -> "Income";
            case EXPENSE -> "Expense";
            default -> type;
        };
    }

    @Override
    public String toString() {
        return label();
    }
}
