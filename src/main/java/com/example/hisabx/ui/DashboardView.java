package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.model.Reports.ProfitAndLoss;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherType;
import com.example.hisabx.service.AccountingService;
import com.example.hisabx.service.ReportService;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;

/** Landing page with key figures, quick actions and the latest vouchers. */
public class DashboardView extends VBox implements Refreshable {

    private final MainShell shell;
    private final AccountingService svc = new AccountingService();
    private final ReportService reports = new ReportService();

    private final Label subtitle = new Label();
    private final Label cashValue = statValue();
    private final Label arValue = statValue();
    private final Label apValue = statValue();
    private final Label profitValue = statValue();
    private final Label cashSub = statSub("");
    private final Label arSub = statSub("Unpaid customer invoices");
    private final Label apSub = statSub("Unpaid supplier bills");
    private final Label profitSub = statSub("");

    private final TableView<Voucher> recentTable = Ui.styledTable();
    private final ObservableList<Voucher> recentData = FXCollections.observableArrayList();

    public DashboardView(MainShell shell) {
        super(16);
        this.shell = shell;

        Button newBtn = Ui.primaryButton("+ New Voucher");
        newBtn.setMinWidth(Region.USE_PREF_SIZE);
        newBtn.setOnAction(e -> shell.newVoucher(VoucherType.RECEIPT));
        subtitle.setMinWidth(0);
        VBox left = new VBox(2, Ui.pageTitle("Dashboard"), subtitle);
        left.setMinWidth(0);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox header = new HBox(10, left, newBtn);
        header.setAlignment(Pos.CENTER_LEFT);

        // Stat cards (wrap onto a second row on narrow screens)
        FlowPane cards = new FlowPane(16, 16,
                statCard("Cash & Bank", cashValue, cashSub, "#4f46e5"),
                statCard("Receivables", arValue, arSub, "#0ea5e9"),
                statCard("Payables", apValue, apSub, "#f59e0b"),
                statCard("Net Profit", profitValue, profitSub, "#10b981"));
        cards.setPrefWrapLength(900);

        // Recent vouchers
        recentTable.setItems(recentData);
        recentTable.getColumns().add(Ui.textCol("No.", Voucher::no, 95));
        recentTable.getColumns().add(Ui.textCol("Date", v -> Ui.date(v.date()), 100));
        recentTable.getColumns().add(Ui.textCol("Type", v -> v.typeEnum().label, 105));
        recentTable.getColumns().add(Ui.textCol("Narration", Voucher::narration, 260));
        recentTable.getColumns().add(Ui.numCol("Amount", Voucher::amount, 115));
        recentTable.setPlaceholder(new Label("No vouchers yet. Use Quick Actions to record your first entry."));
        recentTable.setRowFactory(tv -> {
            TableRow<Voucher> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) shell.openVoucher(row.getItem().id());
            });
            return row;
        });
        VBox.setVgrow(recentTable, Priority.ALWAYS);
        VBox recentCard = Ui.card(Ui.cardTitle("Recent Vouchers"), recentTable);
        VBox.setVgrow(recentCard, Priority.ALWAYS);
        HBox.setHgrow(recentCard, Priority.ALWAYS);

        // Quick actions
        VBox quickBox = new VBox(8);
        for (VoucherType t : VoucherType.values()) {
            Button b = new Button("+  " + t.label);
            b.getStyleClass().add("quick-button");
            b.setMaxWidth(Double.MAX_VALUE);
            b.setOnAction(e -> shell.newVoucher(t));
            quickBox.getChildren().add(b);
        }
        VBox quickCard = Ui.card(Ui.cardTitle("Quick Actions"), quickBox);
        quickCard.setPrefWidth(220);
        quickCard.setMinWidth(205);

        HBox lower = new HBox(16, recentCard, quickCard);
        VBox.setVgrow(lower, Priority.ALWAYS);

        getChildren().addAll(header, cards, lower);
    }

    private static Label statValue() {
        Label l = new Label("0.00");
        l.getStyleClass().add("stat-value");
        return l;
    }

    private static Label statSub(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("stat-sub");
        return l;
    }

    private VBox statCard(String label, Label value, Label sub, String accent) {
        Region bar = new Region();
        bar.setPrefHeight(4);
        bar.setMaxWidth(38);
        bar.setMinWidth(38);
        bar.setStyle("-fx-background-color: " + accent + "; -fx-background-radius: 2;");
        Label l = new Label(label);
        l.getStyleClass().add("stat-label");
        VBox card = new VBox(6, bar, l, value, sub);
        card.getStyleClass().add("card");
        card.setPrefWidth(225);
        card.setMinWidth(215);
        return card;
    }

    @Override
    public void refresh() {
        LocalDate today = Ctx.today();
        subtitle.setText(Ctx.companyName() + "   \u2022   As of " + Ui.date(today));
        cashSub.setText("Cash in hand + bank balances");

        double cash = svc.cashAndBankTotal(today);
        double ar = svc.accountSignedBalance(svc.defaultAccountId("ar"), today);
        double ap = -svc.accountSignedBalance(svc.defaultAccountId("ap"), today);
        ProfitAndLoss pl = reports.profitAndLoss(Ctx.fiscalStart(today), today);

        cashValue.setText(Ui.curr(cash));
        arValue.setText(Ui.curr(ar));
        apValue.setText(Ui.curr(ap));
        profitValue.setText(Ui.curr(pl.netProfit()));
        profitValue.setStyle(pl.netProfit() < 0
                ? "-fx-text-fill: #dc2626; -fx-font-size: 22px; -fx-font-weight: bold;"
                : "-fx-text-fill: #059669; -fx-font-size: 22px; -fx-font-weight: bold;");
        profitSub.setText("Fiscal year " + Ui.date(pl.from()) + " to " + Ui.date(pl.to()));

        recentData.setAll(svc.recentVouchers(10));
    }
}
