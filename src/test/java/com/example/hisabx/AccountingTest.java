package com.example.hisabx;

import com.example.hisabx.db.Database;
import com.example.hisabx.model.Account;
import com.example.hisabx.model.FixedAsset;
import com.example.hisabx.model.Party;
import com.example.hisabx.model.Reports.AgingReport;
import com.example.hisabx.model.Reports.AgingSummary;
import com.example.hisabx.model.Reports.AssetRegisterRow;
import com.example.hisabx.model.Reports.BalanceSheet;
import com.example.hisabx.model.Reports.CashFlow;
import com.example.hisabx.model.Reports.LedgerStatement;
import com.example.hisabx.model.Reports.ProfitAndLoss;
import com.example.hisabx.model.Reports.TrialBalance;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherLine;
import com.example.hisabx.model.VoucherType;
import com.example.hisabx.service.AccountingService;
import com.example.hisabx.service.AssetService;
import com.example.hisabx.service.ReportService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountingTest {

    private AccountingService svc;
    private ReportService reports;
    private AssetService assets;

    @BeforeEach
    void setUp() {
        Database.init(":memory:");
        Ctx.reload();
        svc = new AccountingService();
        reports = new ReportService();
        assets = new AssetService();
    }

    @AfterEach
    void tearDown() {
        Database.close();
    }

    // ------------------------------------------------------------------ helpers

    private Account acc(String code) {
        return svc.accounts(true).stream().filter(a -> a.code().equals(code)).findFirst()
                .orElseThrow(() -> new IllegalStateException("No account " + code));
    }

    private long party(String name, String type) {
        return svc.findOrCreateParty(name, type);
    }

    private long saveVoucher(VoucherType type, LocalDate date, VoucherLine... lines) {
        return svc.saveVoucher(new Voucher(0, null, type.code, date, "REF", type.label + " test", List.of(lines)));
    }

    private static VoucherLine dr(long accountId, double amount) {
        return new VoucherLine(0, 0, accountId, null, null, "", amount, 0);
    }

    private static VoucherLine cr(long accountId, double amount) {
        return new VoucherLine(0, 0, accountId, null, null, "", 0, amount);
    }

    private static VoucherLine drParty(long accountId, long partyId, double amount, LocalDate due) {
        return new VoucherLine(0, 0, accountId, partyId, due, "", amount, 0);
    }

    private static VoucherLine drParty(long accountId, long partyId, double amount) {
        return new VoucherLine(0, 0, accountId, partyId, null, "", amount, 0);
    }

    private static VoucherLine crParty(long accountId, long partyId, double amount) {
        return new VoucherLine(0, 0, accountId, partyId, null, "", 0, amount);
    }

    private static void assertMoney(double expected, double actual, String what) {
        assertEquals(expected, actual, 0.005, what);
    }

    // ------------------------------------------------------------------ tests

    @Test
    void seedProvidesDefaultAccountsAndSettings() {
        assertNotNull(svc.defaultAccount("cash"));
        assertNotNull(svc.defaultAccount("bank"));
        assertNotNull(svc.defaultAccount("ar"));
        assertNotNull(svc.defaultAccount("ap"));
        assertNotNull(svc.defaultAccount("sales"));
        assertNotNull(svc.defaultAccount("purchases"));
        assertNotNull(svc.defaultAccount("depr_expense"));
        assertNotNull(svc.defaultAccount("accum_depr"));
        assertNotNull(svc.defaultAccount("gain_disposal"));
        assertNotNull(svc.defaultAccount("loss_disposal"));
        assertTrue(svc.accounts(false).size() >= 30);
        assertEquals("My Company", svc.setting("company.name", ""));
    }

    @Test
    void voucherValidationRejectsBadInput() {
        long cash = acc("1000").id();
        long sales = acc("4000").id();
        long ar = acc("1100").id();
        LocalDate d = LocalDate.of(2025, 1, 10);

        // Unbalanced
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> saveVoucher(VoucherType.RECEIPT, d, dr(cash, 100), cr(sales, 90)));
        assertTrue(ex.getMessage().contains("not balanced"), ex.getMessage());

        // AR line without party
        assertThrows(IllegalArgumentException.class,
                () -> saveVoucher(VoucherType.SALES, d, dr(ar, 100), cr(sales, 100)));

        // Both debit and credit on one line
        assertThrows(IllegalArgumentException.class, () -> saveVoucher(VoucherType.JOURNAL, d,
                new VoucherLine(0, 0, cash, null, null, "", 10, 10), cr(sales, 10)));

        // Missing date
        assertThrows(IllegalArgumentException.class,
                () -> svc.saveVoucher(new Voucher(0, null, "JOURNAL", null, "", "", List.of(dr(cash, 10), cr(sales, 10)))));

        // Valid receipt gets an auto number and increments
        long id1 = saveVoucher(VoucherType.RECEIPT, d, dr(cash, 100), cr(sales, 100));
        long id2 = saveVoucher(VoucherType.RECEIPT, d, dr(cash, 50), cr(sales, 50));
        assertEquals("REC-0001", svc.voucher(id1).no());
        assertEquals("REC-0002", svc.voucher(id2).no());
        assertEquals("REC-0003", svc.nextVoucherNo("RECEIPT"));
    }

    @Test
    void trialBalanceProfitAndLossAndBalanceSheet() {
        LocalDate y = LocalDate.of(2025, 1, 1);
        long cash = acc("1000").id(), bank = acc("1010").id(), ar = acc("1100").id(),
                ap = acc("2000").id(), capital = acc("3000").id(), sales = acc("4000").id(),
                purchases = acc("5000").id(), rent = acc("6010").id();
        long cust = party("Alpha Traders", Party.CUSTOMER);
        long supp = party("Beta Supplies", Party.SUPPLIER);

        saveVoucher(VoucherType.JOURNAL, y, dr(cash, 100000), cr(capital, 100000));
        saveVoucher(VoucherType.SALES, y.plusDays(1), drParty(ar, cust, 50000, y.plusDays(31)), cr(sales, 50000));
        saveVoucher(VoucherType.RECEIPT, y.plusDays(5), dr(bank, 30000), crParty(ar, cust, 30000));
        saveVoucher(VoucherType.PURCHASE, y.plusDays(10), dr(purchases, 20000), new VoucherLine(0, 0, ap, supp,
                y.plusDays(40), "", 0, 20000));
        saveVoucher(VoucherType.PAYMENT, y.plusDays(12), drParty(ap, supp, 10000), cr(bank, 10000));
        saveVoucher(VoucherType.PAYMENT, y.plusDays(15), dr(rent, 5000), cr(cash, 5000));
        LocalDate asOf = LocalDate.of(2025, 12, 31);

        TrialBalance tb = reports.trialBalance(asOf);
        assertTrue(tb.balanced());
        assertMoney(160000, tb.totalDebit(), "TB debit");
        assertMoney(160000, tb.totalCredit(), "TB credit");

        ProfitAndLoss pl = reports.profitAndLoss(y, asOf);
        assertMoney(50000, pl.totalIncome(), "income");
        assertMoney(25000, pl.totalExpenses(), "expenses");
        assertMoney(25000, pl.netProfit(), "net profit");

        BalanceSheet bs = reports.balanceSheet(asOf);
        assertMoney(135000, bs.totalAssets(), "assets");
        assertMoney(10000, bs.totalLiabilities(), "liabilities");
        assertMoney(125000, bs.totalEquity(), "equity");
        assertMoney(0, bs.difference(), "BS balances");
        // Cash 100000 - 5000 = 95000; Bank 30000 - 10000 = 20000; AR 50000 - 30000 = 20000
        assertMoney(115000, svc.cashAndBankTotal(asOf), "cash + bank");
    }

    @Test
    void cashFlowStatementReconciles() {
        LocalDate y = LocalDate.of(2025, 1, 1);
        long cash = acc("1000").id(), bank = acc("1010").id(), ar = acc("1100").id(),
                ap = acc("2000").id(), capital = acc("3000").id(), sales = acc("4000").id(),
                purchases = acc("5000").id(), rent = acc("6010").id();
        long cust = party("Alpha Traders", Party.CUSTOMER);
        long supp = party("Beta Supplies", Party.SUPPLIER);

        saveVoucher(VoucherType.JOURNAL, y, dr(cash, 100000), cr(capital, 100000));
        saveVoucher(VoucherType.SALES, y.plusDays(1), drParty(ar, cust, 50000, y.plusDays(31)), cr(sales, 50000));
        saveVoucher(VoucherType.RECEIPT, y.plusDays(5), dr(bank, 30000), crParty(ar, cust, 30000));
        saveVoucher(VoucherType.PURCHASE, y.plusDays(10), dr(purchases, 20000), new VoucherLine(0, 0, ap, supp,
                y.plusDays(40), "", 0, 20000));
        saveVoucher(VoucherType.PAYMENT, y.plusDays(12), drParty(ap, supp, 10000), cr(bank, 10000));
        saveVoucher(VoucherType.PAYMENT, y.plusDays(15), dr(rent, 5000), cr(cash, 5000));
        // Internal transfer must not appear in any cash flow category
        saveVoucher(VoucherType.CONTRA, y.plusDays(20), dr(bank, 4000), cr(cash, 4000));

        CashFlow cf = reports.cashFlow(y, LocalDate.of(2025, 12, 31));
        assertMoney(15000, cf.netOperating(), "net operating (30000 - 10000 - 5000)");
        assertMoney(0, cf.netInvesting(), "net investing");
        assertMoney(100000, cf.netFinancing(), "net financing");
        assertMoney(115000, cf.netChange(), "net change");
        assertMoney(0, cf.openingCash(), "opening cash");
        assertMoney(115000, cf.closingCash(), "closing cash");
        assertMoney(cf.closingCash(), cf.openingCash() + cf.netChange(), "reconciles");
    }

    @Test
    void generalLedgerShowsRunningBalance() {
        LocalDate y = LocalDate.of(2025, 1, 1);
        long ar = acc("1100").id(), sales = acc("4000").id(), bank = acc("1010").id();
        long cust = party("Alpha Traders", Party.CUSTOMER);
        saveVoucher(VoucherType.SALES, y, drParty(ar, cust, 1000, y.plusDays(30)), cr(sales, 1000));
        saveVoucher(VoucherType.SALES, y.plusDays(10), drParty(ar, cust, 500, y.plusDays(40)), cr(sales, 500));
        saveVoucher(VoucherType.RECEIPT, y.plusDays(20), dr(bank, 700), crParty(ar, cust, 700));

        LedgerStatement ls = reports.ledger(ar, y, y.plusDays(31));
        assertMoney(0, ls.opening(), "opening");
        assertEquals(3, ls.rows().size());
        assertMoney(1000, ls.rows().get(0).balance(), "running 1");
        assertMoney(1500, ls.rows().get(1).balance(), "running 2");
        assertMoney(800, ls.rows().get(2).balance(), "running 3");
        assertMoney(800, ls.closing(), "closing");

        // A standing balance before the period becomes the opening balance
        LedgerStatement later = reports.ledger(ar, y.plusDays(25), y.plusDays(31));
        assertMoney(800, later.opening(), "later opening");
        assertEquals(0, later.rows().size());
    }

    @Test
    void receivableAgingUsesFifoAndBucketsByDueDate() {
        long ar = acc("1100").id(), sales = acc("4000").id(), bank = acc("1010").id();
        long cust = party("Alpha Traders", Party.CUSTOMER);
        long other = party("Gamma Ltd", Party.CUSTOMER);

        // Invoice 1: 1000, due 31 Jan
        saveVoucher(VoucherType.SALES, LocalDate.of(2025, 1, 1),
                drParty(ar, cust, 1000, LocalDate.of(2025, 1, 31)), cr(sales, 1000));
        // Invoice 2: 2000, due 2 Mar
        saveVoucher(VoucherType.SALES, LocalDate.of(2025, 2, 1),
                drParty(ar, cust, 2000, LocalDate.of(2025, 3, 2)), cr(sales, 2000));
        // Receipt 1500 on 15 Feb -> FIFO clears invoice 1 and leaves 500 of invoice 2 settled
        saveVoucher(VoucherType.RECEIPT, LocalDate.of(2025, 2, 15), dr(bank, 1500), crParty(ar, cust, 1500));
        // Another customer with one invoice due 31 Mar, still in credit terms on 31 Mar
        saveVoucher(VoucherType.SALES, LocalDate.of(2025, 3, 1),
                drParty(ar, other, 700, LocalDate.of(2025, 3, 31)), cr(sales, 700));

        AgingReport r1 = reports.aging(true, LocalDate.of(2025, 3, 31));
        AgingSummary alpha = r1.summary().stream().filter(s -> s.partyName().equals("Alpha Traders")).findFirst().orElseThrow();
        AgingSummary gamma = r1.summary().stream().filter(s -> s.partyName().equals("Gamma Ltd")).findFirst().orElseThrow();
        assertMoney(0, alpha.current(), "alpha current");
        assertMoney(1500, alpha.b1(), "alpha 1-30 (invoice 2 overdue 29 days)");
        assertMoney(0, alpha.b2(), "alpha 31-60");
        assertMoney(1500, alpha.total(), "alpha total");
        assertMoney(700, gamma.current(), "gamma not yet due");

        // Bill-wise detail should show the remaining balance of invoice 2
        var d = r1.details().stream().filter(x -> x.partyName().equals("Alpha Traders")).findFirst().orElseThrow();
        assertEquals("INV-0002", d.voucherNo());
        assertMoney(1500, d.balance(), "open balance of invoice 2");
        assertMoney(500, d.paid(), "allocated to invoice 2");

        // 30 Apr: invoice 2 is 59 days overdue -> 31-60 bucket
        AgingSummary alphaApr = reports.aging(true, LocalDate.of(2025, 4, 30)).summary().stream()
                .filter(s -> s.partyName().equals("Alpha Traders")).findFirst().orElseThrow();
        assertMoney(1500, alphaApr.b2(), "alpha 31-60 on 30 Apr");
        assertMoney(0, alphaApr.b1(), "alpha 1-30 on 30 Apr");

        // 15 Jun: 105 days overdue -> 90+
        AgingSummary alphaJun = reports.aging(true, LocalDate.of(2025, 6, 15)).summary().stream()
                .filter(s -> s.partyName().equals("Alpha Traders")).findFirst().orElseThrow();
        assertMoney(1500, alphaJun.b4(), "alpha 90+ on 15 Jun");

        // Over-payment becomes an advance and clears the open invoice
        saveVoucher(VoucherType.RECEIPT, LocalDate.of(2025, 6, 20), dr(bank, 2000), crParty(ar, cust, 2000));
        AgingSummary alphaJun2 = reports.aging(true, LocalDate.of(2025, 6, 30)).summary().stream()
                .filter(s -> s.partyName().equals("Alpha Traders")).findFirst().orElseThrow();
        assertMoney(0, alphaJun2.total(), "alpha open total after over-payment");
        assertMoney(500, alphaJun2.advance(), "alpha advance");
    }

    @Test
    void payableAgingMirrorsReceivables() {
        long ap = acc("2000").id(), purchases = acc("5000").id(), bank = acc("1010").id();
        long supp = party("Beta Supplies", Party.SUPPLIER);
        saveVoucher(VoucherType.PURCHASE, LocalDate.of(2025, 1, 5),
                dr(purchases, 4000), new VoucherLine(0, 0, ap, supp, LocalDate.of(2025, 2, 4), "", 0, 4000));
        saveVoucher(VoucherType.PAYMENT, LocalDate.of(2025, 1, 25), drParty(ap, supp, 1000), cr(bank, 1000));

        AgingReport rep = reports.aging(false, LocalDate.of(2025, 3, 10));
        assertEquals(1, rep.summary().size());
        AgingSummary s = rep.summary().get(0);
        // Bill due 4 Feb, as of 10 Mar = 34 days overdue -> 31-60 bucket
        assertMoney(3000, s.b2(), "payable 31-60");
        assertMoney(3000, s.total(), "payable total");
    }

    @Test
    void fixedAssetStraightLineDepreciationAndDisposal() {
        long assetAcc = acc("1510").id(), accumAcc = acc("1590").id(), expAcc = acc("6060").id();
        long cash = acc("1000").id(), bank = acc("1010").id();

        long assetId = assets.saveAsset(new FixedAsset(0, "", "Laptop", "Office Equipment", assetAcc, accumAcc, expAcc,
                LocalDate.of(2025, 1, 15), 120000, 0, 5, 0, FixedAsset.STRAIGHT_LINE,
                FixedAsset.ACTIVE, null, 0, ""));
        FixedAsset laptop = assets.asset(assetId);
        assertEquals("FA-0001", laptop.code());

        // Acquisition entry (as the UI would post it on the user's behalf)
        saveVoucher(VoucherType.JOURNAL, LocalDate.of(2025, 1, 15), dr(assetAcc, 120000), cr(cash, 120000));

        // One month charged in the month of acquisition
        assertMoney(2000, assets.dueThrough(laptop, LocalDate.of(2025, 1, 31)), "1 month");
        assertMoney(6000, assets.dueThrough(laptop, LocalDate.of(2025, 3, 31)), "3 months");

        AssetService.DepPostResult res = assets.postDepreciation(LocalDate.of(2025, 3, 31));
        assertEquals(1, res.assetCount());
        assertMoney(6000, res.total(), "posted depreciation");
        assertNotNull(res.voucherNo());
        assertTrue(res.voucherNo().startsWith("JRN-"));
        assertMoney(6000, assets.postedDepreciation(assetId), "posted");

        // Re-posting the same date is idempotent
        AssetService.DepPostResult again = assets.postDepreciation(LocalDate.of(2025, 3, 31));
        assertEquals(0, again.assetCount());
        assertMoney(6000, assets.postedDepreciation(assetId), "still posted");

        // Full year = 12 months = 24000
        assertMoney(24000, assets.dueThrough(laptop, LocalDate.of(2025, 12, 31)), "12 months");
        assets.postDepreciation(LocalDate.of(2025, 12, 31));
        assertMoney(24000, assets.postedDepreciation(assetId), "posted through Dec");

        // Register: book value = 120000 - 24000
        AssetRegisterRow row = assets.register(LocalDate.of(2025, 12, 31)).get(0);
        assertMoney(24000, row.depreciation(), "register depreciation");
        assertMoney(96000, row.bookValue(), "register book value");

        // Dispose in March 2026 for 100000: 15 months total dep = 30000, NBV 90000, gain 10000
        AssetService.DisposalResult disp = assets.dispose(assetId, LocalDate.of(2026, 3, 10), 100000, bank);
        assertMoney(30000, disp.accumulatedDepreciation(), "accum at disposal");
        assertMoney(90000, disp.netBookValue(), "NBV");
        assertMoney(10000, disp.gainLoss(), "gain");
        assertTrue(assets.asset(assetId).disposed());
        assertMoney(30000, assets.postedDepreciation(assetId), "total dep entries");

        // Asset and accumulated depreciation accounts are cleared; gain is income
        TrialBalance tb = reports.trialBalance(LocalDate.of(2026, 3, 31));
        assertTrue(tb.balanced());
        assertMoney(0, svc.accountSignedBalance(assetAcc, LocalDate.of(2026, 3, 31)), "asset account cleared");
        assertMoney(0, svc.accountSignedBalance(accumAcc, LocalDate.of(2026, 3, 31)), "accumulated depreciation cleared");
        ProfitAndLoss pl = reports.profitAndLoss(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 3, 31));
        assertMoney(10000, pl.totalIncome(), "gain on disposal income");
        // The extra 3 months of depreciation (15 months total, not just the 12 posted earlier) must be expensed
        assertMoney(30000, pl.totalExpenses(), "depreciation expense through disposal");

        // No further depreciation preview for a disposed asset
        assertTrue(assets.depreciationPreview(LocalDate.of(2026, 12, 31)).isEmpty());

        // Deleting an asset with posted depreciation is blocked
        assertThrows(IllegalArgumentException.class, () -> assets.deleteAsset(assetId));
    }

    @Test
    void fixedAssetReducingBalanceAndLossOnDisposal() {
        long assetAcc = acc("1530").id(), accumAcc = acc("1590").id(), expAcc = acc("6060").id();
        long bank = acc("1010").id();
        long id = assets.saveAsset(new FixedAsset(0, "FA-0002", "Delivery Van", "Vehicles", assetAcc, accumAcc, expAcc,
                LocalDate.of(2025, 1, 1), 100000, 0, 0, 25, FixedAsset.REDUCING_BALANCE,
                FixedAsset.ACTIVE, null, 0, ""));
        FixedAsset van = assets.asset(id);

        double expected1 = 100000 * 0.25 / 12;
        assertMoney(expected1, assets.dueThrough(van, LocalDate.of(2025, 1, 31)), "1 month reducing balance");
        double expected12 = 100000 * (1 - Math.pow(1 - 0.25 / 12, 12));
        assertMoney(expected12, assets.dueThrough(van, LocalDate.of(2025, 12, 31)), "12 months reducing balance");

        // Salvage value caps depreciation
        long id2 = assets.saveAsset(new FixedAsset(0, "FA-0003", "Old Machine", "Machinery", assetAcc, accumAcc, expAcc,
                LocalDate.of(2020, 1, 1), 10000, 4000, 0, 50, FixedAsset.REDUCING_BALANCE,
                FixedAsset.ACTIVE, null, 0, ""));
        assertMoney(6000, assets.dueThrough(assets.asset(id2), LocalDate.of(2035, 12, 31)), "capped at salvage");

        // Dispose the van for 50000 after one year: NBV ~73801 -> loss
        assets.postDepreciation(LocalDate.of(2025, 12, 31));
        AssetService.DisposalResult disp = assets.dispose(id, LocalDate.of(2026, 1, 15), 50000, bank);
        assertTrue(disp.gainLoss() < 0, "expected a loss");
        assertMoney(50000 - disp.netBookValue(), disp.gainLoss(), "loss = proceeds - NBV");
        TrialBalance tb = reports.trialBalance(LocalDate.of(2026, 1, 31));
        assertTrue(tb.balanced());
        // Only the other asset's depreciation (Old Machine, capped at 6,000) remains in the shared accum account
        assertMoney(-6000, svc.accountSignedBalance(accumAcc, LocalDate.of(2026, 1, 31)),
                "disposed van's accumulated depreciation cleared");
        ProfitAndLoss pl = reports.profitAndLoss(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 31));
        assertEquals(0.0, pl.totalIncome(), 0.005, "no income");
        // expenses = van depreciation through disposal + Old Machine depreciation + loss on disposal
        assertMoney(disp.accumulatedDepreciation() + 6000 - disp.gainLoss(), pl.totalExpenses(),
                "depreciation (both assets) + loss");
    }

    @Test
    void editingAndDeletingVouchersUpdatesReports() {
        LocalDate d = LocalDate.of(2025, 5, 1);
        long cash = acc("1000").id(), sales = acc("4000").id();
        long id = saveVoucher(VoucherType.RECEIPT, d, dr(cash, 100), cr(sales, 100));
        Voucher v = svc.voucher(id);
        Voucher edited = new Voucher(v.id(), v.no(), v.type(), v.date(), "NEWREF", "edited",
                List.of(dr(cash, 250), cr(sales, 250)));
        svc.saveVoucher(edited);
        assertMoney(250, svc.accountSignedBalance(cash, d), "edited balance");
        assertEquals("NEWREF", svc.voucher(id).reference());
        assertEquals(2, svc.voucher(id).lines().size());

        svc.deleteVoucher(id);
        assertMoney(0, svc.accountSignedBalance(cash, d), "balance after delete");
        assertTrue(svc.vouchers(null, null, null, null).isEmpty());
    }

    @Test
    void accountAndPartyDeletionGuards() {
        long cash = acc("1000").id(), sales = acc("4000").id();
        // System account cannot be deleted
        assertThrows(IllegalArgumentException.class, () -> svc.deleteAccount(cash));
        // Custom account can be created, then blocked once used
        long custom = svc.saveAccount(new Account(0, "6100", "Consultancy Fee", "EXPENSE", "Operating Expenses",
                false, false, true));
        assertThrows(IllegalArgumentException.class,
                () -> svc.saveAccount(new Account(0, "6100", "Dup", "EXPENSE", "Operating Expenses", false, false, true)));
        saveVoucher(VoucherType.JOURNAL, LocalDate.of(2025, 1, 1), dr(custom, 10), cr(sales, 10));
        assertThrows(IllegalArgumentException.class, () -> svc.deleteAccount(custom));

        long cust = party("Delta Co", Party.CUSTOMER);
        assertNotNull(svc.party(cust));
        // Lookup is case-insensitive -> returns the existing party
        assertEquals(cust, svc.findOrCreateParty("DELTA CO", Party.BOTH));
        // Creating a second party with the same name (any case) is rejected
        assertThrows(IllegalArgumentException.class,
                () -> svc.saveParty(new Party(0, "delta co", Party.CUSTOMER, "", "", "", true)));
        long ar = acc("1100").id();
        saveVoucher(VoucherType.SALES, LocalDate.of(2025, 1, 2), drParty(ar, cust, 100, null), cr(sales, 100));
        assertThrows(IllegalArgumentException.class, () -> svc.deleteParty(cust));
    }
}
