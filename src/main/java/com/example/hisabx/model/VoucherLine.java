package com.example.hisabx.model;

import java.time.LocalDate;

/** One debit or credit line of a voucher. */
public record VoucherLine(long id, int lineNo, long accountId, Long partyId,
                          LocalDate dueDate, String description, double debit, double credit) {
}
