package com.example.hisabx.model;

/** The six voucher types supported by HisabX. */
public enum VoucherType {
    RECEIPT("RECEIPT", "Receipt", "REC"),
    PAYMENT("PAYMENT", "Payment", "PAY"),
    CONTRA("CONTRA", "Contra", "CON"),
    JOURNAL("JOURNAL", "Journal", "JRN"),
    SALES("SALES", "Sales Invoice", "INV"),
    PURCHASE("PURCHASE", "Purchase Bill", "BILL");

    public final String code;
    public final String label;
    public final String prefix;

    VoucherType(String code, String label, String prefix) {
        this.code = code;
        this.label = label;
        this.prefix = prefix;
    }

    public static VoucherType of(String code) {
        if (code != null) {
            for (VoucherType t : values()) {
                if (t.code.equalsIgnoreCase(code)) return t;
            }
        }
        return JOURNAL;
    }

    @Override
    public String toString() {
        return label;
    }
}
