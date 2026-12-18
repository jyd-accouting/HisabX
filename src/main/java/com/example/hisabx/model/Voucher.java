package com.example.hisabx.model;

import java.time.LocalDate;
import java.util.List;

/** A double-entry voucher with its lines. */
public record Voucher(long id, String no, String type, LocalDate date,
                      String reference, String narration, List<VoucherLine> lines) {

    public VoucherType typeEnum() {
        return VoucherType.of(type);
    }

    public double totalDebit() {
        return lines.stream().mapToDouble(VoucherLine::debit).sum();
    }

    public double totalCredit() {
        return lines.stream().mapToDouble(VoucherLine::credit).sum();
    }

    public double amount() {
        return totalDebit();
    }
}
