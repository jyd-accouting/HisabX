package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.db.Database;
import com.example.hisabx.model.Account;
import com.example.hisabx.model.FixedAsset;
import com.example.hisabx.model.Party;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherLine;
import com.example.hisabx.model.VoucherType;
import com.example.hisabx.service.AccountingService;
import com.example.hisabx.service.AssetService;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Starts the real JavaFX toolkit, builds the main shell with demo data and renders
 * every screen, every report tab and every voucher template to catch runtime errors.
 */
class UiSmokeTest {

    private final AccountingService svc = new AccountingService();
    private final AssetService assets = new AssetService();

    @Test
    void everyViewAndReportRendersWithDemoData() throws Exception {
        Database.init(":memory:");
        Ctx.reload();
        long sampleVoucherId = seedDemoData();

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();

        Platform.startup(() -> {
            try {
                Stage stage = new Stage();
                MainShell shell = new MainShell(stage);
                Scene scene = new Scene(shell, 1280, 760);
                String css = Ui.stylesheet();
                assertNotNull(css, "styles.css must be on the classpath");
                scene.getStylesheets().add(css);
                stage.setScene(scene);
                stage.show();

                for (String key : new String[]{"Dashboard", "Vouchers", "Accounts", "Parties", "Assets", "Reports", "Settings"}) {
                    shell.show(key);
                    shell.applyCss();
                    shell.layout();
                }

                ReportsView reportsView = (ReportsView) shell.view("Reports");
                reportsView.reloadAllTabs();

                // Voucher dialog construction for every template and for editing an existing voucher
                for (VoucherType type : VoucherType.values()) {
                    new VoucherDialog(shell, null, type, null);
                }
                Voucher existing = svc.voucher(sampleVoucherId);
                assertNotNull(existing);
                new VoucherDialog(shell, existing, null, null);

                stage.close();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                latch.countDown();
            }
        });

        boolean done = latch.await(40, TimeUnit.SECONDS);
        Platform.exit();
        Database.close();
        if (!done) fail("JavaFX startup timed out");
        if (failure.get() != null) {
            throw new AssertionError("UI smoke test failed: " + failure.get(), failure.get());
        }
        assertTrue(true);
    }

    private long seedDemoData() {
        LocalDate today = Ctx.today();
        long cash = acc("1000"), bank = acc("1010"), ar = acc("1100"), ap = acc("2000"),
                capital = acc("3000"), sales = acc("4000"), purchases = acc("5000"),
                rent = acc("6010"), equip = acc("1510"), vehicle = acc("1530");
        long accum = svc.defaultAccountId("accum_depr");
        long deprExp = svc.defaultAccountId("depr_expense");

        long customer = svc.findOrCreateParty("Alpha Traders", Party.CUSTOMER);
        long customer2 = svc.findOrCreateParty("Gamma Ltd", Party.CUSTOMER);
        long supplier = svc.findOrCreateParty("Beta Supplies", Party.SUPPLIER);

        save(VoucherType.JOURNAL, today.minusMonths(6), "Opening capital",
                dr(cash, 500000), cr(capital, 500000));
        long firstInvoice = save(VoucherType.SALES, today.minusMonths(2), "Sale of goods on credit",
                drParty(ar, customer, 120000, today.minusMonths(2).plusDays(30)), cr(sales, 120000));
        save(VoucherType.SALES, today.minusMonths(3), "Overdue invoice",
                drParty(ar, customer2, 80000, today.minusMonths(3).plusDays(15)), cr(sales, 80000));
        save(VoucherType.RECEIPT, today.minusMonths(1), "Cheque received from Alpha",
                dr(bank, 100000), crParty(ar, customer, 100000));
        save(VoucherType.PURCHASE, today.minusMonths(2), "Goods purchased on credit",
                dr(purchases, 60000), crPartyBill(ap, supplier, 60000, today.minusMonths(2).plusDays(15)));
        save(VoucherType.PURCHASE, today.minusMonths(4), "Old supplier bill",
                dr(purchases, 30000), crPartyBill(ap, supplier, 30000, today.minusMonths(4).plusDays(10)));
        save(VoucherType.PAYMENT, today.minusMonths(1), "Payment to Beta Supplies",
                drParty(ap, supplier, 40000), cr(bank, 40000));
        save(VoucherType.PAYMENT, today.minusDays(5), "Office rent",
                dr(rent, 15000), cr(cash, 15000));
        save(VoucherType.CONTRA, today.minusDays(3), "Cash deposited into bank",
                dr(bank, 50000), cr(cash, 50000));

        // Fixed asset: straight line, acquired 8 months ago, with acquisition journal + some depreciation posted
        long equipAcc = svc.account(equip).id();
        long eqId = assets.saveAsset(new FixedAsset(0, "", "Office Equipment", "Office Equipment",
                equipAcc, accum, deprExp, today.minusMonths(8), 180000, 0, 5, 0,
                FixedAsset.STRAIGHT_LINE, FixedAsset.ACTIVE, null, 0, ""));
        save(VoucherType.JOURNAL, today.minusMonths(8), "Acquisition of office equipment",
                dr(equip, 180000), cr(bank, 180000));
        assets.postDepreciation(today.minusMonths(2));

        // Second asset: reducing balance, acquired 2 years ago, disposed last month
        long vehId = assets.saveAsset(new FixedAsset(0, "FA-0002", "Delivery Van", "Vehicles",
                svc.account(vehicle).id(), accum, deprExp, today.minusYears(2), 300000, 0, 0, 25,
                FixedAsset.REDUCING_BALANCE, FixedAsset.ACTIVE, null, 0, ""));
        assets.postDepreciation(today.minusMonths(6));
        assets.dispose(vehId, today.minusMonths(1), 150000, bank);

        return firstInvoice;
    }

    private long acc(String code) {
        return svc.accounts(true).stream().filter(a -> a.code().equals(code)).findFirst().orElseThrow().id();
    }

    private long save(VoucherType type, LocalDate date, String narration, VoucherLine... lines) {
        return svc.saveVoucher(new Voucher(0, null, type.code, date, "", narration, List.of(lines)));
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

    private static VoucherLine crPartyBill(long accountId, long partyId, double amount, LocalDate due) {
        return new VoucherLine(0, 0, accountId, partyId, due, "", 0, amount);
    }
}
