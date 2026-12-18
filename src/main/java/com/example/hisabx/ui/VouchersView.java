package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherType;
import com.example.hisabx.service.AccountingService;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** List of all vouchers with filters, plus entry points to create, edit and delete vouchers. */
public class VouchersView extends VBox implements Refreshable {

    private final MainShell shell;
    private final AccountingService svc = new AccountingService();

    private final ComboBox<String> typeFilter = Ui.combo(150);
    private final DatePicker fromPicker = Ui.datePicker(null);
    private final DatePicker toPicker = Ui.datePicker(null);
    private final TextField searchField = Ui.input("Search no., reference, narration, party...");
    private final TableView<Voucher> table = Ui.styledTable();
    private final ObservableList<Voucher> data = FXCollections.observableArrayList();
    private final Label summary = new Label();

    public VouchersView(MainShell shell) {
        super(14);
        this.shell = shell;

        Button newBtn = Ui.primaryButton("+ New Voucher");
        newBtn.setOnAction(e -> newVoucher(defaultNewType()));
        Button editBtn = Ui.secondaryButton("Open / Edit");
        editBtn.setOnAction(e -> editSelected());
        Button deleteBtn = Ui.dangerButton("Delete");
        deleteBtn.setOnAction(e -> deleteSelected());

        HBox header = Ui.header("Vouchers",
                "Receipts, payments, contra, journal, sales invoices and purchase bills",
                newBtn, editBtn, deleteBtn);

        // ---- filter bar ----
        List<String> typeLabels = new ArrayList<>();
        typeLabels.add("All Types");
        for (VoucherType t : VoucherType.values()) typeLabels.add(t.label);
        typeFilter.setItems(FXCollections.observableArrayList(typeLabels));
        typeFilter.setValue("All Types");
        typeFilter.setOnAction(e -> reload());

        LocalDate today = Ctx.today();
        fromPicker.setValue(Ctx.fiscalStart(today));
        toPicker.setValue(today);
        fromPicker.valueProperty().addListener((o, a, b) -> reload());
        toPicker.valueProperty().addListener((o, a, b) -> reload());

        searchField.setPrefWidth(260);
        searchField.textProperty().addListener((o, a, b) -> reload());

        var filters = Ui.flowBar(14, 8,
                Ui.fieldBox("Type", typeFilter),
                Ui.fieldBox("From", fromPicker),
                Ui.fieldBox("To", toPicker),
                Ui.fieldBox("Search", searchField));
        VBox filterCard = new VBox(filters);
        filterCard.getStyleClass().add("card");
        filterCard.setPadding(new Insets(12, 16, 12, 16));

        // ---- table ----
        table.setItems(data);
        table.getColumns().add(Ui.textCol("Voucher No", Voucher::no, 105));
        table.getColumns().add(Ui.textCol("Type", v -> v.typeEnum().label, 115));
        table.getColumns().add(Ui.textCol("Date", v -> Ui.date(v.date()), 105));
        table.getColumns().add(Ui.textCol("Reference", Voucher::reference, 150));
        table.getColumns().add(Ui.textCol("Narration", Voucher::narration, 320));
        table.getColumns().add(Ui.numCol("Amount", Voucher::amount, 130));
        table.setPlaceholder(new Label("No vouchers found. Click \u201c+ New Voucher\u201d to record your first entry."));
        table.setRowFactory(tv -> {
            TableRow<Voucher> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) openVoucher(row.getItem().id());
            });
            return row;
        });
        VBox.setVgrow(table, Priority.ALWAYS);

        summary.getStyleClass().add("page-subtitle");
        HBox footer = new HBox(summary);

        getChildren().addAll(header, filterCard, table, footer);
    }

    @Override
    public void refresh() {
        reload();
    }

    private void reload() {
        String typeCode = selectedTypeCode();
        List<Voucher> list = svc.vouchers(typeCode, fromPicker.getValue(), toPicker.getValue(), searchField.getText());
        data.setAll(list);
        double total = 0;
        for (Voucher v : list) total += v.amount();
        summary.setText(list.size() + " voucher(s)   \u2022   Total amount: " + Ui.curr(total));
    }

    private String selectedTypeCode() {
        String sel = typeFilter.getValue();
        if (sel == null || sel.equals("All Types")) return null;
        for (VoucherType t : VoucherType.values()) {
            if (t.label.equals(sel)) return t.code;
        }
        return null;
    }

    private VoucherType defaultNewType() {
        String code = selectedTypeCode();
        return code == null ? VoucherType.RECEIPT : VoucherType.of(code);
    }

    public void newVoucher(VoucherType type) {
        new VoucherDialog(shell, null, type, this::reload).show();
    }

    public void openVoucher(long id) {
        Voucher v = svc.voucher(id);
        if (v == null) {
            Ui.error("Voucher not found. It may have been deleted.");
            reload();
            return;
        }
        new VoucherDialog(shell, v, null, this::reload).show();
    }

    private void editSelected() {
        Voucher v = table.getSelectionModel().getSelectedItem();
        if (v == null) {
            Ui.info("Select a voucher from the list first (or double-click a row to open it).");
            return;
        }
        openVoucher(v.id());
    }

    private void deleteSelected() {
        Voucher v = table.getSelectionModel().getSelectedItem();
        if (v == null) {
            Ui.info("Select a voucher from the list first.");
            return;
        }
        if (!Ui.confirm("Delete voucher " + v.no() + "?\n\nThis will remove the voucher and update all reports.")) return;
        try {
            svc.deleteVoucher(v.id());
            reload();
        } catch (Exception e) {
            Ui.error("Could not delete the voucher:\n" + e.getMessage());
        }
    }
}
