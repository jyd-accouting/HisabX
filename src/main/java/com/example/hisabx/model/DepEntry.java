package com.example.hisabx.model;

import java.time.LocalDate;

/** A posted depreciation amount for one fixed asset. */
public record DepEntry(long id, long assetId, Long voucherId, LocalDate postingDate, double amount) {
}
