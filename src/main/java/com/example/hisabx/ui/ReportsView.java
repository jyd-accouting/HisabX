package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.model.Account;
import com.example.hisabx.model.Reports.AgingDetail;
import com.example.hisabx.model.Reports.AgingReport;
import com.example.hisabx.model.Reports.AgingSummary;
import com.example.hisabx.model.Reports.AssetRegisterRow;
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
import com.example.hisabx.service.AccountingService;
import com.example.hisabx.service.AssetService;
import com.example.hisabx.service.ReportService;
import com.example.hisabx.util.Nums;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * All reports in one screen: Trial Balance, Profit & Loss, Balance Sheet, Cash Flow,
 * Receivable / Payable Aging, General Ledger and the Fixed Asset Register.
 */
public class ReportsView extends VBox implements Refreshable {

    private final ReportService reports = new ReportService();
    private final AccountingService svc = new AccountingService();
    private final AssetService assets = new AssetService();
    private final TabPane tabs = new TabPane();

    public ReportsView() {
        super(14);

        HBox header = Ui.header("Reports",
                "Financial statements, aging schedules and the ledger - generated automatically from your vouchers");

        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
                buildTrialBalanceTab(),
                buildProfitAndLossTab(),
                buildBalanceSheetTab(),
                buildCashFlowTab(),
                buildAgingTab(true),
                buildAgingTab(false),
                buildLedgerTab(),
                buildAssetRegisterTab());
        tabs.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (b != null && b.getUserData() instanceof Runnable r) r.run();
        });
        VBox.setVgrow(tabs, Priority.ALWAYS);

        getChildren().addAll(header, tabs);
    }

    @Override
    public void refresh() {
        Tab t = tabs.getSelectionModel().getSelectedItem();
        if (t != null && t.getUserData() instanceof Runnable r) r.run();
    }

    /** Selects and loads every report tab (used by the UI smoke test). */
    void reloadAllTabs() {
        for (Tab t : tabs.getTabs()) {
            tabs.getSelectionModel().select(t);
            if (t.getUserData() instanceof Runnable r) r.run();
        }
    }

    // ------------------------------------------------------------------ common helpers

    private static LocalDate dateOr(DatePicker dp, LocalDate fallback) {
        return dp.getValue() == null ? fallback : dp.getValue();
    }

    private static String csvNum(double v) {
        return String.format(Locale.US, "%.2f", Nums.round2(v));
    }

    private static String drCr(double signed) {
        double r = Nums.round2(signed);
        if (Math.abs(r) < 0.005) return "0.00";
        return r > 0 ? Nums.fmt(r) + " Dr" : Nums.fmt(-r) + " Cr";
    }

    private Button exportButton(String fileName, Supplier<Csv> supplier) {
        Button b = Ui.secondaryButton("Export CSV");
        b.setOnAction(e -> {
            Csv csv = supplier.get();
            if (csv == null) return;
            Ui.exportCsv(getScene() == null ? null : getScene().getWindow(), fileName, csv.headers(), csv.rows());
        });
        return b;
    }

    private record Csv(List<String> headers, List<List<String>> rows) {
    }

    private static VBox tabContent(Node... nodes) {
        VBox v = new VBox(10, nodes);
        v.setPadding(new Insets(6, 0, 0, 0));
        return v;
    }

    private static VBox exportAligned(Button b) {
        VBox v = new VBox(b);
        v.setAlignment(Pos.BOTTOM_LEFT);
        return v;
    }

    // ------------------------------------------------------------------ statement view

    private static final class StatementView extends VBox {

        StatementView() {
            getStyleClass().add("card");
            setSpacing(0);
            setPadding(new Insets(10));
        }

        void title(String text) {
            Label l = new Label(text);
            l.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: #0f172a; -fx-padding: 4 8 2 8;");
            getChildren().add(l);
        }

        void period(String text) {
            Label l = new Label(text);
            l.setStyle("-fx-font-size: 12px; -fx-text-fill: #64748b; -fx-padding: 0 8 6 8;");
            getChildren().add(l);
        }

        void section(String text) {
            Label l = new Label(text);
            l.setMaxWidth(Double.MAX_VALUE);
            l.setStyle("-fx-font-weight: bold; -fx-text-fill: #0f172a; -fx-font-size: 12px; "
                    + "-fx-background-color: #f1f5f9; -fx-padding: 7 10; -fx-background-radius: 6;");
            VBox.setMargin(l, new Insets(8, 0, 2, 0));
            getChildren().add(l);
        }

        void group(String text) {
            Label l = new Label(text);
            l.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 8 8 2 16;");
            getChildren().add(l);
        }

        void line(String label, double amount, int level) {
            row(label, Ui.money(amount),
                    "-fx-text-fill: #1e293b; -fx-padding: 5 8 5 " + (14 + level * 16) + ";",
                    "-fx-text-fill: #1e293b; -fx-padding: 5 10 5 8; -fx-font-weight: normal;", null);
        }

        void lineColored(String label, double amount, int level, String color) {
            row(label, Ui.money(amount),
                    "-fx-text-fill: " + color + "; -fx-padding: 5 8 5 " + (14 + level * 16) + ";",
                    "-fx-text-fill: " + color + "; -fx-padding: 5 10 5 8;", null);
        }

        void subtotal(String label, double amount) {
            row(label, Ui.money(amount),
                    "-fx-font-weight: bold; -fx-text-fill: #334155; -fx-padding: 6 8 5 16; "
                            + "-fx-border-color: #e2e8f0 transparent transparent transparent; -fx-border-width: 1 0 0 0;",
                    "-fx-font-weight: bold; -fx-text-fill: #334155; -fx-padding: 6 10 5 8; "
                            + "-fx-border-color: #e2e8f0 transparent transparent transparent; -fx-border-width: 1 0 0 0;",
                    null);
        }

        void grand(String label, double amount, String amountColor) {
            String c = amountColor == null ? "#0f172a" : amountColor;
            row(label, Ui.money(amount),
                    "-fx-font-weight: bold; -fx-text-fill: " + c + "; -fx-font-size: 14px; -fx-padding: 9 10;",
                    "-fx-font-weight: bold; -fx-text-fill: " + c + "; -fx-font-size: 14px; -fx-padding: 9 10;",
                    "-fx-background-color: #eef2ff; -fx-background-radius: 6; -fx-border-radius: 20;");
            VBox.setMargin(getChildren().get(getChildren().size() - 1), new Insets(8, 0, 2, 0));
        }

        void note(String text, String color) {
            Label l = new Label(text);
            l.setStyle("-fx-text-fill: " + color + "; -fx-font-weight: bold; -fx-padding: 8 10 4 10;");
            getChildren().add(l);
        }

        void empty() {
            Label l = new Label("(no items)");
            l.setStyle("-fx-text-fill: #94a3b8; -fx-padding: 5 8 5 30; -fx-font-style: italic;");
            getChildren().add(l);
        }

        private void row(String label, String amountText, String labelStyle, String amountStyle, String rowStyle) {
            Label l = new Label(label);
            l.setStyle(labelStyle);
            Label a = new Label(amountText);
            a.setStyle(amountStyle);
            a.setMinWidth(160);
            a.setAlignment(Pos.CENTER_RIGHT);
            HBox h = new HBox(10, l, a);
            HBox.setHgrow(l, Priority.ALWAYS);
            h.setAlignment(Pos.CENTER_LEFT);
            h.setMaxWidth(Double.MAX_VALUE);
            if (rowStyle != null) h.setStyle(rowStyle);
            getChildren().add(h);
        }
    }

    // ------------------------------------------------------------------ 1. Trial Balance

    private Tab buildTrialBalanceTab() {
        DatePicker asOf = Ui.datePicker(Ctx.today());
        TableView<TbRow> table = Ui.styledTable();
        table.getColumns().add(Ui.textCol("Code", r -> r.account().code(), 80));
        table.getColumns().add(Ui.textCol("Account", r -> r.account().name(), 280));
        table.getColumns().add(Ui.textCol("Type", r -> r.account().typeLabel(), 100));
        table.getColumns().add(Ui.numCol("Debit", TbRow::debit, 140));
        table.getColumns().add(Ui.numCol("Credit", TbRow::credit, 140));
        table.setPlaceholder(new Label("No balances as of the selected date."));

        Label totalDr = Ui.totalLabel("Total Debit: 0.00");
        Label totalCr = Ui.totalLabel("Total Credit: 0.00");
        Label status = Ui.totalLabel("");
        HBox footer = new HBox(24, totalDr, totalCr, Ui.spacer(), status);
        footer.getStyleClass().add("totals-bar");
        footer.setAlignment(Pos.CENTER_LEFT);

        TrialBalance[] current = new TrialBalance[1];
        Runnable reload = () -> {
            LocalDate d = dateOr(asOf, Ctx.today());
            TrialBalance tb = reports.trialBalance(d);
            current[0] = tb;
            table.setItems(FXCollections.observableArrayList(tb.rows()));
            totalDr.setText("Total Debit: " + Ui.curr(tb.totalDebit()));
            totalCr.setText("Total Credit: " + Ui.curr(tb.totalCredit()));
            if (tb.balanced()) {
                status.setText("Balanced \u2713");
                status.setStyle("-fx-text-fill: #059669; -fx-font-weight: bold; -fx-font-size: 14px;");
            } else {
                status.setText("Out of balance by " + Ui.curr(tb.totalDebit() - tb.totalCredit()));
                status.setStyle("-fx-text-fill: #dc2626; -fx-font-weight: bold; -fx-font-size: 14px;");
            }
        };
        asOf.valueProperty().addListener((o, a, b) -> reload.run());

        Button export = exportButton("trial-balance-" + Ctx.today() + ".csv", () -> {
            if (current[0] == null) return null;
            TrialBalance tb = current[0];
            List<List<String>> rows = new ArrayList<>();
            for (TbRow r : tb.rows()) {
                rows.add(List.of(r.account().code(), r.account().name(), r.account().typeLabel(),
                        csvNum(r.debit()), csvNum(r.credit())));
            }
            rows.add(List.of("", "TOTAL", "", csvNum(tb.totalDebit()), csvNum(tb.totalCredit())));
            return new Csv(List.of("Code", "Account", "Type", "Debit", "Credit"), rows);
        });

        HBox controls = new HBox(12, Ui.fieldBox("As of Date", asOf), exportAligned(export));
        controls.setAlignment(Pos.BOTTOM_LEFT);
        VBox.setVgrow(table, Priority.ALWAYS);

        Tab tab = new Tab("Trial Balance", tabContent(controls, table, footer));
        tab.setUserData(reload);
        return tab;
    }

    // ------------------------------------------------------------------ 2. Profit & Loss

    private Tab buildProfitAndLossTab() {
        DatePicker from = Ui.datePicker(Ctx.fiscalStart(Ctx.today()));
        DatePicker to = Ui.datePicker(Ctx.today());
        ScrollPane scroll = new ScrollPane();
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        ProfitAndLoss[] current = new ProfitAndLoss[1];
        Runnable reload = () -> {
            LocalDate f = dateOr(from, Ctx.fiscalStart(Ctx.today()));
            LocalDate t = dateOr(to, Ctx.today());
            if (f.isAfter(t)) {
                scroll.setContent(new Label("The From date must not be after the To date."));
                current[0] = null;
                return;
            }
            ProfitAndLoss pl = reports.profitAndLoss(f, t);
            current[0] = pl;
            StatementView sv = new StatementView();
            sv.title("Profit & Loss Statement");
            sv.period("Period: " + Ui.date(f) + " to " + Ui.date(t) + "   |   Amounts in " + Ctx.currency());
            sv.section("INCOME");
            if (pl.income().isEmpty()) sv.empty();
            else {
                for (StatementGroup g : pl.income()) {
                    sv.group(g.group());
                    for (StatementLine l : g.lines()) sv.line(l.account().code() + "   " + l.account().name(), l.amount(), 1);
                    sv.subtotal("Total " + g.group(), g.total());
                }
            }
            sv.grand("Total Income", pl.totalIncome(), null);
            sv.section("EXPENSES");
            if (pl.expenses().isEmpty()) sv.empty();
            else {
                for (StatementGroup g : pl.expenses()) {
                    sv.group(g.group());
                    for (StatementLine l : g.lines()) sv.line(l.account().code() + "   " + l.account().name(), l.amount(), 1);
                    sv.subtotal("Total " + g.group(), g.total());
                }
            }
            sv.grand("Total Expenses", pl.totalExpenses(), null);
            boolean profit = pl.netProfit() >= 0;
            sv.grand(profit ? "NET PROFIT" : "NET LOSS",
                    profit ? pl.netProfit() : -pl.netProfit(), profit ? "#059669" : "#dc2626");
            scroll.setContent(sv);
        };
        from.valueProperty().addListener((o, a, b) -> reload.run());
        to.valueProperty().addListener((o, a, b) -> reload.run());

        Button export = exportButton("profit-and-loss-" + Ctx.today() + ".csv", () -> {
            if (current[0] == null) return null;
            ProfitAndLoss pl = current[0];
            List<List<String>> rows = new ArrayList<>();
            rows.add(List.of("INCOME"));
            for (StatementGroup g : pl.income()) {
                for (StatementLine l : g.lines()) rows.add(List.of(l.account().code(), l.account().name(), csvNum(l.amount())));
                rows.add(List.of("", "Total " + g.group(), csvNum(g.total())));
            }
            rows.add(List.of("", "TOTAL INCOME", csvNum(pl.totalIncome())));
            rows.add(List.of("EXPENSES"));
            for (StatementGroup g : pl.expenses()) {
                for (StatementLine l : g.lines()) rows.add(List.of(l.account().code(), l.account().name(), csvNum(l.amount())));
                rows.add(List.of("", "Total " + g.group(), csvNum(g.total())));
            }
            rows.add(List.of("", "TOTAL EXPENSES", csvNum(pl.totalExpenses())));
            rows.add(List.of("", pl.netProfit() >= 0 ? "NET PROFIT" : "NET LOSS", csvNum(Math.abs(pl.netProfit()))));
            return new Csv(List.of("Code", "Particulars", "Amount"), rows);
        });

        HBox controls = new HBox(12, Ui.fieldBox("From", from), Ui.fieldBox("To", to), exportAligned(export));
        controls.setAlignment(Pos.BOTTOM_LEFT);

        Tab tab = new Tab("Profit & Loss", tabContent(controls, scroll));
        tab.setUserData(reload);
        return tab;
    }

    // ------------------------------------------------------------------ 3. Balance Sheet

    private static void addGroups(StatementView sv, List<StatementGroup> groups) {
        if (groups.isEmpty()) {
            sv.empty();
            return;
        }
        for (StatementGroup g : groups) {
            sv.group(g.group());
            for (StatementLine l : g.lines()) sv.line(l.account().code() + "   " + l.account().name(), l.amount(), 1);
            sv.subtotal("Total " + g.group(), g.total());
        }
    }

    private Tab buildBalanceSheetTab() {
        DatePicker asOf = Ui.datePicker(Ctx.today());
        ScrollPane scroll = new ScrollPane();
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        BalanceSheet[] current = new BalanceSheet[1];
        Runnable reload = () -> {
            LocalDate d = dateOr(asOf, Ctx.today());
            BalanceSheet bs = reports.balanceSheet(d);
            current[0] = bs;
            StatementView sv = new StatementView();
            sv.title("Balance Sheet");
            sv.period("As of " + Ui.date(d) + "   |   Amounts in " + Ctx.currency());

            sv.section("ASSETS");
            addGroups(sv, bs.assets());
            sv.grand("TOTAL ASSETS", bs.totalAssets(), null);

            sv.section("LIABILITIES");
            addGroups(sv, bs.liabilities());
            sv.grand("Total Liabilities", bs.totalLiabilities(), null);

            sv.section("EQUITY");
            addGroups(sv, bs.equity());
            sv.grand("Total Equity", bs.totalEquity(), null);

            sv.grand("TOTAL LIABILITIES & EQUITY", bs.totalEquityAndLiabilities(), null);

            double diff = bs.difference();
            if (Math.abs(diff) < 0.005) {
                sv.note("Balance sheet is in balance \u2713", "#059669");
            } else {
                sv.note("Out of balance by " + Ui.money(diff) + " - check the vouchers", "#dc2626");
            }
            scroll.setContent(sv);
        };
        asOf.valueProperty().addListener((o, a, b) -> reload.run());

        Button export = exportButton("balance-sheet-" + Ctx.today() + ".csv", () -> {
            if (current[0] == null) return null;
            BalanceSheet bs = current[0];
            List<List<String>> rows = new ArrayList<>();
            rows.add(List.of("ASSETS"));
            for (StatementGroup g : bs.assets()) {
                for (StatementLine l : g.lines()) rows.add(List.of(l.account().code(), l.account().name(), csvNum(l.amount())));
            }
            rows.add(List.of("", "TOTAL ASSETS", csvNum(bs.totalAssets())));
            rows.add(List.of("LIABILITIES"));
            for (StatementGroup g : bs.liabilities()) {
                for (StatementLine l : g.lines()) rows.add(List.of(l.account().code(), l.account().name(), csvNum(l.amount())));
            }
            rows.add(List.of("", "TOTAL LIABILITIES", csvNum(bs.totalLiabilities())));
            rows.add(List.of("EQUITY"));
            for (StatementGroup g : bs.equity()) {
                for (StatementLine l : g.lines()) rows.add(List.of(l.account().code(), l.account().name(), csvNum(l.amount())));
            }
            rows.add(List.of("", "TOTAL EQUITY", csvNum(bs.totalEquity())));
            rows.add(List.of("", "TOTAL LIABILITIES & EQUITY", csvNum(bs.totalEquityAndLiabilities())));
            return new Csv(List.of("Code", "Particulars", "Amount"), rows);
        });

        HBox controls = new HBox(12, Ui.fieldBox("As of Date", asOf), exportAligned(export));
        controls.setAlignment(Pos.BOTTOM_LEFT);

        Tab tab = new Tab("Balance Sheet", tabContent(controls, scroll));
        tab.setUserData(reload);
        return tab;
    }

    // ------------------------------------------------------------------ 4. Cash Flow

    private Tab buildCashFlowTab() {
        DatePicker from = Ui.datePicker(Ctx.fiscalStart(Ctx.today()));
        DatePicker to = Ui.datePicker(Ctx.today());
        ScrollPane scroll = new ScrollPane();
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        CashFlow[] current = new CashFlow[1];
        Runnable reload = () -> {
            LocalDate f = dateOr(from, Ctx.fiscalStart(Ctx.today()));
            LocalDate t = dateOr(to, Ctx.today());
            if (f.isAfter(t)) {
                scroll.setContent(new Label("The From date must not be after the To date."));
                current[0] = null;
                return;
            }
            CashFlow cf = reports.cashFlow(f, t);
            current[0] = cf;
            StatementView sv = new StatementView();
            sv.title("Cash Flow Statement");
            sv.period("Period: " + Ui.date(f) + " to " + Ui.date(t) + "   |   Amounts in " + Ctx.currency());

            sv.section("OPERATING ACTIVITIES");
            addCashRows(sv, cf.operating());
            sv.subtotal("Net Cash from Operating Activities", cf.netOperating());

            sv.section("INVESTING ACTIVITIES");
            addCashRows(sv, cf.investing());
            sv.subtotal("Net Cash from Investing Activities", cf.netInvesting());

            sv.section("FINANCING ACTIVITIES");
            addCashRows(sv, cf.financing());
            sv.subtotal("Net Cash from Financing Activities", cf.netFinancing());

            sv.grand("Net Increase / (Decrease) in Cash", cf.netChange(), null);
            sv.line("Cash & Bank at beginning of period", cf.openingCash(), 0);
            sv.grand("Cash & Bank at end of period", cf.closingCash(), null);

            double sections = Nums.round2(cf.netOperating() + cf.netInvesting() + cf.netFinancing());
            if (Math.abs(sections - cf.netChange()) < 0.005) {
                sv.note("Reconciles with the cash & bank balances in the Trial Balance \u2713", "#059669");
            } else {
                sv.note("Note: classified sections (" + Ui.money(sections) + ") differ from the net change in cash ("
                        + Ui.money(cf.netChange()) + ")", "#b45309");
            }
            scroll.setContent(sv);
        };
        from.valueProperty().addListener((o, a, b) -> reload.run());
        to.valueProperty().addListener((o, a, b) -> reload.run());

        Button export = exportButton("cash-flow-" + Ctx.today() + ".csv", () -> {
            if (current[0] == null) return null;
            CashFlow cf = current[0];
            List<List<String>> rows = new ArrayList<>();
            rows.add(List.of("OPERATING ACTIVITIES"));
            for (CashFlowRow r : cf.operating()) rows.add(List.of("", r.label(), csvNum(r.amount())));
            rows.add(List.of("", "Net Cash from Operating Activities", csvNum(cf.netOperating())));
            rows.add(List.of("INVESTING ACTIVITIES"));
            for (CashFlowRow r : cf.investing()) rows.add(List.of("", r.label(), csvNum(r.amount())));
            rows.add(List.of("", "Net Cash from Investing Activities", csvNum(cf.netInvesting())));
            rows.add(List.of("FINANCING ACTIVITIES"));
            for (CashFlowRow r : cf.financing()) rows.add(List.of("", r.label(), csvNum(r.amount())));
            rows.add(List.of("", "Net Cash from Financing Activities", csvNum(cf.netFinancing())));
            rows.add(List.of("", "Net Increase / (Decrease) in Cash", csvNum(cf.netChange())));
            rows.add(List.of("", "Cash & Bank at beginning of period", csvNum(cf.openingCash())));
            rows.add(List.of("", "Cash & Bank at end of period", csvNum(cf.closingCash())));
            return new Csv(List.of("Section", "Particulars", "Amount"), rows);
        });

        HBox controls = new HBox(12, Ui.fieldBox("From", from), Ui.fieldBox("To", to), exportAligned(export));
        controls.setAlignment(Pos.BOTTOM_LEFT);

        Tab tab = new Tab("Cash Flow", tabContent(controls, scroll));
        tab.setUserData(reload);
        return tab;
    }

    private static void addCashRows(StatementView sv, List<CashFlowRow> rows) {
        if (rows.isEmpty()) {
            sv.empty();
            return;
        }
        for (CashFlowRow r : rows) {
            if (r.amount() < 0) sv.lineColored(r.label(), r.amount(), 1, "#b91c1c");
            else sv.lineColored(r.label(), r.amount(), 1, "#047857");
        }
    }

    // ------------------------------------------------------------------ 5 & 6. Aging

    private Tab buildAgingTab(boolean receivable) {
        String name = receivable ? "Receivable Aging" : "Payable Aging";
        DatePicker asOf = Ui.datePicker(Ctx.today());

        TableView<AgingSummary> summaryTable = Ui.styledTable();
        summaryTable.getColumns().add(Ui.textCol("Party", AgingSummary::partyName, 230));
        summaryTable.getColumns().add(Ui.numCol("Current", AgingSummary::current, 105));
        summaryTable.getColumns().add(Ui.numCol("1 - 30", AgingSummary::b1, 100));
        summaryTable.getColumns().add(Ui.numCol("31 - 60", AgingSummary::b2, 100));
        summaryTable.getColumns().add(Ui.numCol("61 - 90", AgingSummary::b3, 100));
        summaryTable.getColumns().add(Ui.numCol("90+", AgingSummary::b4, 100));
        summaryTable.getColumns().add(Ui.numCol("Total", AgingSummary::total, 110));
        summaryTable.getColumns().add(Ui.numCol("Advance", AgingSummary::advance, 105));
        summaryTable.setPrefHeight(250);
        summaryTable.setMinHeight(140);
        summaryTable.setPlaceholder(new Label(receivable
                ? "No outstanding receivables as of the selected date."
                : "No outstanding payables as of the selected date."));

        Label totals = Ui.totalLabel("");
        totals.setWrapText(true);
        HBox totalsBar = new HBox(totals);
        totalsBar.getStyleClass().add("totals-bar");

        Label detailTitle = Ui.cardTitle("Bill-wise details");
        TableView<AgingDetail> detailTable = Ui.styledTable();
        detailTable.getColumns().add(Ui.textCol("Party", AgingDetail::partyName, 180));
        detailTable.getColumns().add(Ui.textCol("Doc No.", AgingDetail::voucherNo, 95));
        detailTable.getColumns().add(Ui.textCol("Doc Date", d -> Ui.date(d.date()), 95));
        detailTable.getColumns().add(Ui.textCol("Due Date", d -> Ui.date(d.dueDate()), 95));
        detailTable.getColumns().add(Ui.numCol("Doc Amount", AgingDetail::amount, 110));
        detailTable.getColumns().add(Ui.numCol("Allocated", AgingDetail::paid, 105));
        detailTable.getColumns().add(Ui.numCol("Balance", AgingDetail::balance, 110));
        detailTable.getColumns().add(Ui.centerCol("Days Overdue", d -> String.valueOf(d.daysOverdue()), 95));
        detailTable.getColumns().add(Ui.centerCol("Bucket", AgingDetail::bucket, 85));
        detailTable.setPlaceholder(new Label("No open items."));
        VBox.setVgrow(detailTable, Priority.ALWAYS);

        AgingReport[] current = new AgingReport[1];

        Runnable updateDetails = () -> {
            AgingReport rep = current[0];
            if (rep == null) return;
            AgingSummary sel = summaryTable.getSelectionModel().getSelectedItem();
            List<AgingDetail> rows = new ArrayList<>();
            for (AgingDetail d : rep.details()) {
                if (sel == null || d.partyId() == sel.partyId()) rows.add(d);
            }
            detailTable.setItems(FXCollections.observableArrayList(rows));
            detailTitle.setText(sel == null ? "Bill-wise details - all parties"
                    : "Bill-wise details - " + sel.partyName());
        };

        summaryTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> updateDetails.run());

        Runnable reload = () -> {
            LocalDate d = dateOr(asOf, Ctx.today());
            AgingReport rep = reports.aging(receivable, d);
            current[0] = rep;
            summaryTable.getSelectionModel().clearSelection();
            summaryTable.setItems(FXCollections.observableArrayList(rep.summary()));
            double c = 0, b1 = 0, b2 = 0, b3 = 0, b4 = 0, t = 0, adv = 0;
            for (AgingSummary s : rep.summary()) {
                c += s.current();
                b1 += s.b1();
                b2 += s.b2();
                b3 += s.b3();
                b4 += s.b4();
                t += s.total();
                adv += s.advance();
            }
            totals.setText("Total Outstanding: " + Ui.curr(t)
                    + "      Current: " + Ui.curr(c)
                    + "      1-30: " + Ui.curr(b1)
                    + "      31-60: " + Ui.curr(b2)
                    + "      61-90: " + Ui.curr(b3)
                    + "      90+: " + Ui.curr(b4)
                    + "      Advances: " + Ui.curr(adv));
            updateDetails.run();
        };
        asOf.valueProperty().addListener((o, a, b) -> reload.run());

        Button export = exportButton((receivable ? "receivable-aging-" : "payable-aging-") + Ctx.today() + ".csv", () -> {
            if (current[0] == null) return null;
            AgingReport rep = current[0];
            List<List<String>> rows = new ArrayList<>();
            double c = 0, b1 = 0, b2 = 0, b3 = 0, b4 = 0, t = 0, adv = 0;
            for (AgingSummary s : rep.summary()) {
                rows.add(List.of(s.partyName(), csvNum(s.current()), csvNum(s.b1()), csvNum(s.b2()),
                        csvNum(s.b3()), csvNum(s.b4()), csvNum(s.total()), csvNum(s.advance())));
                c += s.current();
                b1 += s.b1();
                b2 += s.b2();
                b3 += s.b3();
                b4 += s.b4();
                t += s.total();
                adv += s.advance();
            }
            rows.add(List.of("TOTAL", csvNum(c), csvNum(b1), csvNum(b2), csvNum(b3), csvNum(b4), csvNum(t), csvNum(adv)));
            return new Csv(List.of("Party", "Current", "1-30", "31-60", "61-90", "90+", "Total", "Advance"), rows);
        });

        HBox controls = new HBox(12, Ui.fieldBox("As of Date", asOf), exportAligned(export));
        controls.setAlignment(Pos.BOTTOM_LEFT);
        Label hint = new Label(receivable
                ? "Open customer invoices are matched oldest-due-first against receipts, then bucketed by days past due."
                : "Open supplier bills are matched oldest-due-first against payments, then bucketed by days past due.");
        hint.getStyleClass().add("page-subtitle");

        Tab tab = new Tab(name, tabContent(controls, hint, summaryTable, totalsBar, detailTitle, detailTable));
        tab.setUserData(reload);
        return tab;
    }

    // ------------------------------------------------------------------ 7. General Ledger

    private Tab buildLedgerTab() {
        ComboBox<Account> accountCombo = Ui.comboOf(340, svc.accounts(true));
        Account def = svc.defaultAccount("ar");
        if (def != null) accountCombo.setValue(def);
        accountCombo.setOnAction(e -> { });
        DatePicker from = Ui.datePicker(Ctx.fiscalStart(Ctx.today()));
        DatePicker to = Ui.datePicker(Ctx.today());

        Label titleLabel = Ui.cardTitle("Ledger");
        Label openingLabel = Ui.totalLabel("Opening Balance: 0.00");
        Label closingLabel = Ui.totalLabel("Closing Balance: 0.00");

        TableView<LedgerRow> table = Ui.styledTable();
        table.getColumns().add(Ui.textCol("Date", r -> Ui.date(r.date()), 95));
        table.getColumns().add(Ui.textCol("Voucher No", LedgerRow::voucherNo, 95));
        table.getColumns().add(Ui.textCol("Type", r -> r.type() == null ? "" : com.example.hisabx.model.VoucherType.of(r.type()).label, 95));
        table.getColumns().add(Ui.textCol("Description", LedgerRow::description, 240));
        table.getColumns().add(Ui.textCol("Party", LedgerRow::party, 140));
        table.getColumns().add(Ui.numCol("Debit", LedgerRow::debit, 105));
        table.getColumns().add(Ui.numCol("Credit", LedgerRow::credit, 105));
        table.getColumns().add(Ui.textCol("Balance", r -> drCr(r.balance()), 115));
        table.setPlaceholder(new Label("No transactions for this account in the selected period."));

        LedgerStatement[] current = new LedgerStatement[1];
        Runnable reload = () -> {
            Account a = accountCombo.getValue();
            if (a == null) {
                current[0] = null;
                titleLabel.setText("Ledger - select an account");
                table.setItems(FXCollections.observableArrayList());
                openingLabel.setText("Opening Balance: 0.00");
                closingLabel.setText("Closing Balance: 0.00");
                return;
            }
            LocalDate f = dateOr(from, Ctx.fiscalStart(Ctx.today()));
            LocalDate t = dateOr(to, Ctx.today());
            if (f.isAfter(t)) {
                current[0] = null;
                titleLabel.setText("Ledger - the From date must not be after the To date");
                table.setItems(FXCollections.observableArrayList());
                return;
            }
            LedgerStatement ls = reports.ledger(a.id(), f, t);
            current[0] = ls;
            titleLabel.setText("Ledger: " + a.label() + "    (" + Ui.date(f) + " to " + Ui.date(t) + ")");
            openingLabel.setText("Opening Balance: " + drCr(ls.opening()));
            closingLabel.setText("Closing Balance: " + drCr(ls.closing()));
            table.setItems(FXCollections.observableArrayList(ls.rows()));
        };
        accountCombo.valueProperty().addListener((o, a, b) -> reload.run());
        from.valueProperty().addListener((o, a, b) -> reload.run());
        to.valueProperty().addListener((o, a, b) -> reload.run());

        Button export = exportButton("general-ledger-" + Ctx.today() + ".csv", () -> {
            if (current[0] == null) return null;
            LedgerStatement ls = current[0];
            List<List<String>> rows = new ArrayList<>();
            rows.add(List.of("", "", "", "Opening Balance", "", "", "", drCr(ls.opening())));
            for (LedgerRow r : ls.rows()) {
                rows.add(List.of(Ui.dateIso(r.date()), r.voucherNo(), r.type(), r.description(), r.party(),
                        csvNum(r.debit()), csvNum(r.credit()), drCr(r.balance())));
            }
            rows.add(List.of("", "", "", "Closing Balance", "", "", "", drCr(ls.closing())));
            return new Csv(List.of("Date", "Voucher No", "Type", "Description", "Party", "Debit", "Credit", "Balance"), rows);
        });

        var controls = Ui.flowBar(12, 8,
                Ui.fieldBox("Account", accountCombo),
                Ui.fieldBox("From", from),
                Ui.fieldBox("To", to),
                exportAligned(export));

        HBox footer = new HBox(24, openingLabel, closingLabel, Ui.spacer());
        footer.getStyleClass().add("totals-bar");
        footer.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(table, Priority.ALWAYS);
        Tab tab = new Tab("General Ledger", tabContent(controls, titleLabel, table, footer));
        tab.setUserData(reload);
        return tab;
    }

    // ------------------------------------------------------------------ 8. Fixed asset register

    private Tab buildAssetRegisterTab() {
        DatePicker asOf = Ui.datePicker(Ctx.today());
        TableView<AssetRegisterRow> table = Ui.styledTable();
        table.getColumns().add(Ui.textCol("Code", r -> r.asset().code(), 60));
        table.getColumns().add(Ui.textCol("Asset Name", r -> r.asset().name(), 140));
        table.getColumns().add(Ui.textCol("Category", r -> r.asset().category(), 125));
        table.getColumns().add(Ui.textCol("Acquired", r -> Ui.date(r.asset().acquisitionDate()), 95));
        table.getColumns().add(Ui.numCol("Cost", r -> r.asset().cost(), 100));
        table.getColumns().add(Ui.numCol("Salvage", r -> r.asset().salvage(), 80));
        table.getColumns().add(Ui.numCol("Depreciation", AssetRegisterRow::depreciation, 100));
        table.getColumns().add(Ui.numCol("Book Value", AssetRegisterRow::bookValue, 100));
        table.getColumns().add(Ui.textCol("Method", r -> r.asset().methodLabel(), 135));
        table.getColumns().add(Ui.centerCol("Status", r -> r.asset().disposed()
                ? "Disposed " + Ui.date(r.asset().disposalDate()) : "Active", 150));
        table.setPlaceholder(new Label("No fixed assets in the register."));

        Label totals = Ui.totalLabel("");
        HBox footer = new HBox(totals);
        footer.getStyleClass().add("totals-bar");

        List<AssetRegisterRow>[] current = new List[1];
        Runnable reload = () -> {
            LocalDate d = dateOr(asOf, Ctx.today());
            List<AssetRegisterRow> rows = assets.register(d);
            current[0] = rows;
            table.setItems(FXCollections.observableArrayList(rows));
            double cost = 0, dep = 0, nbv = 0;
            for (AssetRegisterRow r : rows) {
                cost += r.asset().cost();
                dep += r.depreciation();
                nbv += r.bookValue();
            }
            totals.setText("Total Cost: " + Ui.curr(cost) + "      Depreciation: " + Ui.curr(dep)
                    + "      Net Book Value: " + Ui.curr(nbv) + "      Assets: " + rows.size());
        };
        asOf.valueProperty().addListener((o, a, b) -> reload.run());

        Button export = exportButton("fixed-asset-register-" + Ctx.today() + ".csv", () -> {
            if (current[0] == null) return null;
            List<List<String>> rows = new ArrayList<>();
            double cost = 0, dep = 0, nbv = 0;
            for (AssetRegisterRow r : current[0]) {
                rows.add(List.of(r.asset().code(), r.asset().name(), r.asset().category(),
                        Ui.dateIso(r.asset().acquisitionDate()), csvNum(r.asset().cost()), csvNum(r.asset().salvage()),
                        r.asset().methodLabel(), csvNum(r.depreciation()), csvNum(r.bookValue()),
                        r.asset().disposed() ? "Disposed " + Ui.dateIso(r.asset().disposalDate()) : "Active"));
                cost += r.asset().cost();
                dep += r.depreciation();
                nbv += r.bookValue();
            }
            rows.add(List.of("", "TOTAL", "", "", csvNum(cost), "", "", csvNum(dep), csvNum(nbv), ""));
            return new Csv(List.of("Code", "Asset Name", "Category", "Acquired", "Cost", "Salvage",
                    "Method", "Depreciation", "Book Value", "Status"), rows);
        });

        HBox controls = new HBox(12, Ui.fieldBox("As of Date", asOf), exportAligned(export));
        controls.setAlignment(Pos.BOTTOM_LEFT);
        VBox.setVgrow(table, Priority.ALWAYS);

        Tab tab = new Tab("Fixed Asset Register", tabContent(controls, table, footer));
        tab.setUserData(reload);
        return tab;
    }
}
