package com.example.hisabx.service;

import com.example.hisabx.db.Database;
import com.example.hisabx.model.Account;
import com.example.hisabx.model.Reports.AgingDetail;
import com.example.hisabx.model.Reports.AgingReport;
import com.example.hisabx.model.Reports.AgingSummary;
import com.example.hisabx.model.Reports.BalanceSheet;
import com.example.hisabx.model.Reports.CashFlow;
import com.example.hisabx.model.Reports.CashFlowRow;
import com.example.hisabx.model.Reports.LedgerRow;
import com.example.hisabx.model.Reports.LedgerStatement;
import com.example.hisabx.model.Reports.ProfitAndLoss;
import com.example.hisabx.model.Reports.StatementGroup;
import com.example.hisabx.model.Reports.StatementLine;
import com.example.hisabx.model.Reports.TbRow;
import com.example.hisabx.model.Reports.TrialBalance;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherLine;
import com.example.hisabx.util.Nums;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Generates financial statements and the general ledger directly from the posted vouchers.
 */
public class ReportService {

    private static final double EPS = 0.005;

    private final AccountingService svc = new AccountingService();

    private record AccBal(Account account, double dr, double cr) {
        double signed() {
            return dr - cr;
        }

        double natural() {
            return account.debitNormal() ? dr - cr : cr - dr;
        }
    }

    private List<AccBal> balancesAsOf(LocalDate asOf) {
        Map<Long, double[]> totals = svc.totalsAsOf(asOf);
        List<AccBal> rows = new ArrayList<>();
        for (Account a : svc.accounts(true)) {
            double[] t = totals.getOrDefault(a.id(), new double[]{0, 0});
            rows.add(new AccBal(a, t[0], t[1]));
        }
        return rows;
    }

    private List<AccBal> balancesBetween(LocalDate from, LocalDate to) {
        Map<Long, double[]> toT = svc.totalsAsOf(to);
        Map<Long, double[]> fromT = from == null ? Map.of() : svc.totalsAsOf(from.minusDays(1));
        List<AccBal> rows = new ArrayList<>();
        for (Account a : svc.accounts(true)) {
            double[] t1 = toT.getOrDefault(a.id(), new double[]{0, 0});
            double[] t0 = fromT.getOrDefault(a.id(), new double[]{0, 0});
            rows.add(new AccBal(a, t1[0] - t0[0], t1[1] - t0[1]));
        }
        return rows;
    }

    // ------------------------------------------------------------------ Trial Balance

    public TrialBalance trialBalance(LocalDate asOf) {
        List<TbRow> rows = new ArrayList<>();
        double totalDr = 0, totalCr = 0;
        for (AccBal b : balancesAsOf(asOf)) {
            double net = Nums.round2(b.signed());
            if (Math.abs(net) < EPS) continue;
            if (net > 0) {
                rows.add(new TbRow(b.account(), net, 0));
                totalDr += net;
            } else {
                rows.add(new TbRow(b.account(), 0, -net));
                totalCr += -net;
            }
        }
        return new TrialBalance(asOf, rows, Nums.round2(totalDr), Nums.round2(totalCr));
    }

    // ------------------------------------------------------------------ Profit & Loss

    private record Grouped(List<StatementGroup> groups, double total) {
    }

    private Grouped groupAccounts(List<AccBal> balances, String type, boolean income) {
        Map<String, List<StatementLine>> byGroup = new TreeMap<>();
        for (AccBal b : balances) {
            if (!type.equals(b.account().type())) continue;
            double amount = Nums.round2(income ? b.cr - b.dr : b.dr - b.cr);
            if (Math.abs(amount) < EPS) continue;
            byGroup.computeIfAbsent(b.account().group(), k -> new ArrayList<>())
                    .add(new StatementLine(b.account(), amount));
        }
        List<StatementGroup> groups = new ArrayList<>();
        double total = 0;
        for (Map.Entry<String, List<StatementLine>> e : byGroup.entrySet()) {
            e.getValue().sort(Comparator.comparing(l -> l.account().code()));
            double gt = 0;
            for (StatementLine l : e.getValue()) gt += l.amount();
            gt = Nums.round2(gt);
            groups.add(new StatementGroup(e.getKey(), e.getValue(), gt));
            total += gt;
        }
        return new Grouped(groups, Nums.round2(total));
    }

    public ProfitAndLoss profitAndLoss(LocalDate from, LocalDate to) {
        List<AccBal> balances = balancesBetween(from, to);
        Grouped income = groupAccounts(balances, Account.INCOME, true);
        Grouped expenses = groupAccounts(balances, Account.EXPENSE, false);
        double net = Nums.round2(income.total() - expenses.total());
        return new ProfitAndLoss(from, to, income.groups(), income.total(), expenses.groups(), expenses.total(), net);
    }

    // ------------------------------------------------------------------ Balance Sheet

    public BalanceSheet balanceSheet(LocalDate asOf) {
        List<AccBal> balances = balancesAsOf(asOf);

        Map<String, List<StatementLine>> assetMap = new TreeMap<>();
        Map<String, List<StatementLine>> liabilityMap = new TreeMap<>();
        Map<String, List<StatementLine>> equityMap = new TreeMap<>();
        double netProfit = 0;

        for (AccBal b : balances) {
            Account a = b.account();
            double amount = Nums.round2(b.natural());
            switch (a.type()) {
                case Account.ASSET -> {
                    if (Math.abs(amount) >= EPS)
                        assetMap.computeIfAbsent(a.group(), k -> new ArrayList<>()).add(new StatementLine(a, amount));
                }
                case Account.LIABILITY -> {
                    if (Math.abs(amount) >= EPS)
                        liabilityMap.computeIfAbsent(a.group(), k -> new ArrayList<>()).add(new StatementLine(a, amount));
                }
                case Account.EQUITY -> {
                    if (Math.abs(amount) >= EPS)
                        equityMap.computeIfAbsent(a.group(), k -> new ArrayList<>()).add(new StatementLine(a, amount));
                }
                case Account.INCOME -> netProfit += b.natural();
                case Account.EXPENSE -> netProfit -= b.natural();
                default -> {
                }
            }
        }
        netProfit = Nums.round2(netProfit);

        List<StatementGroup> assets = toGroups(assetMap);
        List<StatementGroup> liabilities = toGroups(liabilityMap);
        List<StatementGroup> equity = toGroups(equityMap);

        double totalAssets = sumGroups(assets);
        double totalLiabilities = sumGroups(liabilities);
        double equityFromAccounts = sumGroups(equity);

        if (Math.abs(netProfit) >= EPS) {
            // Unclosed current-period earnings: profit increases equity, a loss reduces it.
            Account synthetic = new Account(0, "", "Profit for the period (unclosed)", Account.EQUITY, "Equity",
                    false, false, true);
            List<StatementLine> lines = equityMap.computeIfAbsent("Equity", k -> new ArrayList<>());
            lines.add(new StatementLine(synthetic, netProfit));
            equity = toGroups(equityMap);
        }
        double totalEquity = Nums.round2(equityFromAccounts + netProfit);
        return new BalanceSheet(asOf, assets, totalAssets, liabilities, totalLiabilities, equity, totalEquity, netProfit);
    }

    private List<StatementGroup> toGroups(Map<String, List<StatementLine>> map) {
        List<StatementGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<StatementLine>> e : map.entrySet()) {
            e.getValue().sort(Comparator.comparing(l -> l.account().code()));
            double t = 0;
            for (StatementLine l : e.getValue()) t += l.amount();
            groups.add(new StatementGroup(e.getKey(), e.getValue(), Nums.round2(t)));
        }
        return groups;
    }

    private static double sumGroups(List<StatementGroup> groups) {
        double t = 0;
        for (StatementGroup g : groups) t += g.total();
        return Nums.round2(t);
    }

    // ------------------------------------------------------------------ Cash Flow (direct)

    private boolean isInvesting(Account a) {
        if (!Account.ASSET.equals(a.type()) || a.cash()) return false;
        if (a.id() == svc.defaultAccountId("ar")) return false;
        String g = a.group().toLowerCase();
        return g.contains("fixed") || g.contains("invest") || g.contains("intangible") || g.contains("other asset");
    }

    private boolean isFinancing(Account a) {
        if (Account.EQUITY.equals(a.type())) return true;
        return Account.LIABILITY.equals(a.type()) && a.group().toLowerCase().contains("long");
    }

    public CashFlow cashFlow(LocalDate from, LocalDate to) {
        List<Account> allAccounts = svc.accounts(true);
        Map<Long, Account> byId = new HashMap<>();
        for (Account a : allAccounts) byId.put(a.id(), a);

        Map<String, Double> operating = new TreeMap<>();
        Map<String, Double> investing = new TreeMap<>();
        Map<String, Double> financing = new TreeMap<>();

        for (Voucher v : svc.vouchersInPeriod(from, to)) {
            double netCash = 0;
            List<VoucherLine> counter = new ArrayList<>();
            for (VoucherLine l : v.lines()) {
                Account a = byId.get(l.accountId());
                if (a == null) continue;
                if (a.cash()) netCash += l.debit() - l.credit();
                else counter.add(l);
            }
            netCash = Nums.round2(netCash);
            if (Math.abs(netCash) < EPS || counter.isEmpty()) continue;

            String category = "OPERATING";
            for (VoucherLine l : counter) {
                Account a = byId.get(l.accountId());
                if (a == null) continue;
                if (isInvesting(a)) {
                    category = "INVESTING";
                    break;
                }
                if (isFinancing(a)) category = "FINANCING";
            }

            VoucherLine primary = counter.get(0);
            double primaryAbs = Math.abs(primary.debit() - primary.credit());
            for (VoucherLine l : counter) {
                double abs = Math.abs(l.debit() - l.credit());
                if (abs > primaryAbs) {
                    primary = l;
                    primaryAbs = abs;
                }
            }
            Account pa = byId.get(primary.accountId());
            String label = pa == null ? "Other" : pa.name();
            Map<String, Double> target = switch (category) {
                case "INVESTING" -> investing;
                case "FINANCING" -> financing;
                default -> operating;
            };
            target.merge(label, netCash, Double::sum);
        }

        List<CashFlowRow> opRows = rows(operating);
        List<CashFlowRow> invRows = rows(investing);
        List<CashFlowRow> finRows = rows(financing);
        double netOp = sumRows(opRows), netInv = sumRows(invRows), netFin = sumRows(finRows);
        double opening = svc.cashAndBankTotal(from.minusDays(1));
        double closing = svc.cashAndBankTotal(to);
        double netChange = Nums.round2(closing - opening);
        return new CashFlow(from, to, opRows, netOp, invRows, netInv, finRows, netFin, netChange, opening, closing);
    }

    private static List<CashFlowRow> rows(Map<String, Double> map) {
        List<CashFlowRow> list = new ArrayList<>();
        for (Map.Entry<String, Double> e : map.entrySet()) {
            double amt = Nums.round2(e.getValue());
            if (Math.abs(amt) >= EPS) list.add(new CashFlowRow(e.getKey(), amt));
        }
        list.sort((a, b) -> {
            int c = Double.compare(b.amount(), a.amount());
            return c != 0 ? c : a.label().compareToIgnoreCase(b.label());
        });
        return list;
    }

    private static double sumRows(List<CashFlowRow> rows) {
        double t = 0;
        for (CashFlowRow r : rows) t += r.amount();
        return Nums.round2(t);
    }

    // ------------------------------------------------------------------ General Ledger

    public LedgerStatement ledger(long accountId, LocalDate from, LocalDate to) {
        Account account = svc.account(accountId);
        if (account == null) throw new IllegalArgumentException("Account not found.");
        double opening = svc.accountSignedBalance(accountId, from.minusDays(1));
        double running = opening;
        List<LedgerRow> rows = new ArrayList<>();
        String sql = """
                SELECT v.voucher_date, v.voucher_no, v.voucher_type, v.narration, v.reference,
                       l.description, l.debit, l.credit, p.name AS party_name
                FROM voucher_lines l
                JOIN vouchers v ON v.id = l.voucher_id
                LEFT JOIN parties p ON p.id = l.party_id
                WHERE l.account_id = ? AND v.voucher_date >= ? AND v.voucher_date <= ?
                ORDER BY v.voucher_date, v.id, l.line_no, l.id
                """;
        try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setString(2, from.toString());
            ps.setString(3, to.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    double dr = Nums.round2(rs.getDouble("debit"));
                    double cr = Nums.round2(rs.getDouble("credit"));
                    running = Nums.round2(running + dr - cr);
                    String desc = firstNonBlank(rs.getString("description"), rs.getString("narration"),
                            rs.getString("reference"));
                    String party = rs.getString("party_name");
                    LocalDate date = LocalDate.parse(rs.getString("voucher_date"));
                    rows.add(new LedgerRow(date, rs.getString("voucher_no"), rs.getString("voucher_type"), desc,
                            party == null ? "" : party, dr, cr, running));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return new LedgerStatement(account, from, to, opening, rows, running);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v;
        return "";
    }

    // ------------------------------------------------------------------ Aging

    /**
     * Receivable / payable aging as of a date.
     * Invoices (or bills) are matched against receipts (or payments) of the same party
     * using FIFO - oldest due date first. Remaining open amounts are bucketed by days past due.
     */
    public AgingReport aging(boolean receivable, LocalDate asOf) {
        long controlId = svc.defaultAccountId(receivable ? "ar" : "ap");
        Map<Long, String> partyNames = new HashMap<>();
        for (var p : svc.parties(true)) partyNames.put(p.id(), p.name());

        record OpenLine(long lineId, long partyId, String voucherNo, LocalDate date, LocalDate dueDate,
                        double amount, boolean isDocument) {
        }

        List<OpenLine> documents = new ArrayList<>();
        List<OpenLine> settlements = new ArrayList<>();

        String sql = """
                SELECT l.id, l.party_id, l.due_date, l.debit, l.credit, v.voucher_no, v.voucher_date
                FROM voucher_lines l JOIN vouchers v ON v.id = l.voucher_id
                WHERE l.account_id = ? AND v.voucher_date <= ?
                ORDER BY v.voucher_date, v.id, l.line_no
                """;
        try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            ps.setLong(1, controlId);
            ps.setString(2, asOf.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long pid = rs.getLong("party_id");
                    Long partyId = rs.wasNull() ? 0L : pid;
                    String dueStr = rs.getString("due_date");
                    LocalDate date = LocalDate.parse(rs.getString("voucher_date"));
                    LocalDate due = dueStr == null || dueStr.isBlank() ? date : LocalDate.parse(dueStr);
                    double dr = Nums.round2(rs.getDouble("debit"));
                    double cr = Nums.round2(rs.getDouble("credit"));
                    boolean isDoc = receivable ? dr > 0 : cr > 0;
                    double amount = receivable ? (dr > 0 ? dr : cr) : (cr > 0 ? cr : dr);
                    OpenLine ol = new OpenLine(rs.getLong("id"), partyId, rs.getString("voucher_no"), date, due,
                            Nums.round2(amount), isDoc);
                    if (isDoc) documents.add(ol);
                    else settlements.add(ol);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }

        // Group by party
        Map<Long, List<OpenLine>> docsByParty = new LinkedHashMap<>();
        Map<Long, List<OpenLine>> setByParty = new LinkedHashMap<>();
        for (OpenLine d : documents) docsByParty.computeIfAbsent(d.partyId(), k -> new ArrayList<>()).add(d);
        for (OpenLine s : settlements) setByParty.computeIfAbsent(s.partyId(), k -> new ArrayList<>()).add(s);

        List<String> buckets = List.of("Current", "1-30", "31-60", "61-90", "90+");
        List<AgingSummary> summaries = new ArrayList<>();
        List<AgingDetail> details = new ArrayList<>();

        List<Long> partyIds = new ArrayList<>(docsByParty.keySet());
        partyIds.sort(Comparator.comparing(id -> partyNames.getOrDefault(id, "")));

        for (Long partyId : partyIds) {
            String partyName = partyId == 0 ? "(No Party)" : partyNames.getOrDefault(partyId, "(Unknown)");
            List<OpenLine> docs = docsByParty.get(partyId);
            docs.sort(Comparator.comparing(OpenLine::dueDate).thenComparing(OpenLine::date).thenComparing(OpenLine::lineId));
            List<OpenLine> sets = new ArrayList<>(setByParty.getOrDefault(partyId, List.of()));
            sets.sort(Comparator.comparing(OpenLine::date).thenComparing(OpenLine::lineId));

            double[] remaining = new double[docs.size()];
            for (int i = 0; i < docs.size(); i++) remaining[i] = docs.get(i).amount();

            double pool = 0;
            for (OpenLine s : sets) pool += s.amount();

            for (int i = 0; i < docs.size() && pool > EPS; i++) {
                double apply = Math.min(pool, remaining[i]);
                remaining[i] = Nums.round2(remaining[i] - apply);
                pool = Nums.round2(pool - apply);
            }

            double[] b = new double[5];
            double total = 0;
            for (int i = 0; i < docs.size(); i++) {
                OpenLine d = docs.get(i);
                double bal = Nums.round2(remaining[i]);
                if (bal < EPS) continue;
                long days = java.time.temporal.ChronoUnit.DAYS.between(d.dueDate(), asOf);
                int bucketIdx;
                String bucket;
                if (days <= 0) {
                    bucketIdx = 0;
                    bucket = buckets.get(0);
                } else if (days <= 30) {
                    bucketIdx = 1;
                    bucket = buckets.get(1);
                } else if (days <= 60) {
                    bucketIdx = 2;
                    bucket = buckets.get(2);
                } else if (days <= 90) {
                    bucketIdx = 3;
                    bucket = buckets.get(3);
                } else {
                    bucketIdx = 4;
                    bucket = buckets.get(4);
                }
                b[bucketIdx] += bal;
                total += bal;
                details.add(new AgingDetail(partyId, partyName, d.voucherNo(), d.date(), d.dueDate(),
                        d.amount(), Nums.round2(d.amount() - bal), bal, Math.max(0, days), bucket));
            }
            double advance = pool >= EPS ? Nums.round2(pool) : 0;
            summaries.add(new AgingSummary(partyId, partyName, Nums.round2(b[0]), Nums.round2(b[1]),
                    Nums.round2(b[2]), Nums.round2(b[3]), Nums.round2(b[4]), Nums.round2(total), advance));
        }
        return new AgingReport(receivable, asOf, summaries, details);
    }

    /** Convenience: single-value receivable (or payable) balance of one party as of a date. */
    public double partyControlBalance(long partyId, boolean receivable, LocalDate asOf) {
        long controlId = svc.defaultAccountId(receivable ? "ar" : "ap");
        String sql = """
                SELECT COALESCE(SUM(l.debit - l.credit), 0)
                FROM voucher_lines l JOIN vouchers v ON v.id = l.voucher_id
                WHERE l.account_id = ? AND l.party_id = ? AND v.voucher_date <= ?
                """;
        try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            ps.setLong(1, controlId);
            ps.setLong(2, partyId);
            ps.setString(3, asOf.toString());
            try (ResultSet rs = ps.executeQuery()) {
                double net = rs.next() ? rs.getDouble(1) : 0;
                return Nums.round2(receivable ? net : -net);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
