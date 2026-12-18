package com.example.hisabx.model;

import java.time.LocalDate;
import java.util.List;

/** Container for the read-only result types produced by the report services. */
public final class Reports {

    private Reports() {
    }

    // ---------- Trial Balance ----------
    public record TbRow(Account account, double debit, double credit) {
    }

    public record TrialBalance(LocalDate asOf, List<TbRow> rows, double totalDebit, double totalCredit) {
        public boolean balanced() {
            return Math.abs(totalDebit - totalCredit) < 0.005;
        }
    }

    // ---------- Financial statements ----------
    public record StatementLine(Account account, double amount) {
    }

    public record StatementGroup(String group, List<StatementLine> lines, double total) {
    }

    public record ProfitAndLoss(LocalDate from, LocalDate to, List<StatementGroup> income, double totalIncome,
                                List<StatementGroup> expenses, double totalExpenses, double netProfit) {
    }

    public record BalanceSheet(LocalDate asOf, List<StatementGroup> assets, double totalAssets,
                               List<StatementGroup> liabilities, double totalLiabilities,
                               List<StatementGroup> equity, double totalEquity, double netProfit) {
        public double totalEquityAndLiabilities() {
            return totalLiabilities + totalEquity;
        }

        public double difference() {
            return totalAssets - totalEquityAndLiabilities();
        }
    }

    public record CashFlowRow(String label, double amount) {
    }

    public record CashFlow(LocalDate from, LocalDate to, List<CashFlowRow> operating, double netOperating,
                           List<CashFlowRow> investing, double netInvesting, List<CashFlowRow> financing,
                           double netFinancing, double netChange, double openingCash, double closingCash) {
    }

    // ---------- General Ledger ----------
    public record LedgerRow(LocalDate date, String voucherNo, String type, String description, String party,
                            double debit, double credit, double balance) {
    }

    public record LedgerStatement(Account account, LocalDate from, LocalDate to, double opening,
                                  List<LedgerRow> rows, double closing) {
    }

    // ---------- Receivable / Payable Aging ----------
    public record AgingSummary(long partyId, String partyName, double current, double b1, double b2,
                               double b3, double b4, double total, double advance) {
    }

    public record AgingDetail(long partyId, String partyName, String voucherNo, LocalDate date, LocalDate dueDate,
                              double amount, double paid, double balance, long daysOverdue, String bucket) {
    }

    public record AgingReport(boolean receivable, LocalDate asOf, List<AgingSummary> summary,
                              List<AgingDetail> details) {
    }

    // ---------- Fixed asset register ----------
    public record AssetRegisterRow(FixedAsset asset, double depreciation, double bookValue) {
    }
}
