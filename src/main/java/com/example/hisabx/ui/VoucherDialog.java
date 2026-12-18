package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.model.Account;
import com.example.hisabx.model.Party;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherLine;
import com.example.hisabx.model.VoucherType;
import com.example.hisabx.service.AccountingService;
import com.example.hisabx.util.Nums;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Modal dialog for creating and editing vouchers of all six types.
 * A voucher is a balanced set of debit / credit lines; account and party fields accept typing.
 */
public class VoucherDialog {

    private static final double W_ACC = 215, W_PARTY = 120, W_DUE = 118, W_DR = 88, W_CR = 88, W_DEL = 30;

    private final MainShell shell;
    private final AccountingService svc = new AccountingService();
    private final Runnable onSaved;
    private final Voucher existing;
    private final boolean isNew;

    private final Stage stage = new Stage();
    private VoucherType currentType;

    private final List<Account> accounts = new ArrayList<>();
    private final List<Party> parties = new ArrayList<>();
    private final Map<Long, Account> accountById = new HashMap<>();
    private final Map<Long, Party> partyById = new HashMap<>();

    private final ComboBox<VoucherType> typeCombo = new ComboBox<>();
    private final Label noValue = new Label();
    private final DatePicker datePicker = Ui.datePicker(Ctx.today());
    private final TextField refField = Ui.input("Optional reference (e.g. invoice / cheque no.)");
    private final TextField narrationField = Ui.input("Short description / narration");

    private final VBox linesBox = new VBox(6);
    private final List<LineRow> rows = new ArrayList<>();

    private final Label totalDebit = new Label("Total Debit: 0.00");
    private final Label totalCredit = new Label("Total Credit: 0.00");
    private final Label difference = new Label("Difference: 0.00");

    public VoucherDialog(MainShell shell, Voucher existing, VoucherType newType, Runnable onSaved) {
        this.shell = shell;
        this.existing = existing;
        this.isNew = existing == null;
        this.onSaved = onSaved;
        this.currentType = isNew ? (newType == null ? VoucherType.RECEIPT : newType) : existing.typeEnum();

        accounts.addAll(svc.accounts(false));
        for (Account a : accounts) accountById.put(a.id(), a);
        parties.addAll(svc.parties(true));
        for (Party p : parties) partyById.put(p.id(), p);

        buildUi();
        if (isNew) applyTemplate();
        else loadExisting();
    }

    public void show() {
        stage.showAndWait();
    }

    // ------------------------------------------------------------------ layout

    private void buildUi() {
        stage.initOwner(shell.window());
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(isNew ? "New Voucher" : "Edit Voucher " + existing.no());
        double w = Ui.fitWidth(1040);
        double h = Ui.fitHeight(720);
        stage.setWidth(w);
        stage.setHeight(h);
        stage.setMinWidth(Math.min(880, w));
        stage.setMinHeight(Math.min(560, h));

        Label title = new Label(isNew ? "New Voucher" : "Edit Voucher");
        title.getStyleClass().add("dialog-title");
        Label hint = new Label(isNew ? "Pick the voucher type, then fill in the lines. Debit and credit must balance."
                : "Update the voucher details and save.");
        hint.getStyleClass().add("page-subtitle");
        VBox titleBox = new VBox(2, title, hint);

        // Type / number / date
        typeCombo.getStyleClass().add("input");
        typeCombo.setPrefWidth(180);
        typeCombo.setItems(FXCollections.observableArrayList(VoucherType.values()));
        typeCombo.setValue(currentType);
        typeCombo.setDisable(!isNew);
        typeCombo.setOnAction(e -> {
            VoucherType selected = typeCombo.getValue();
            if (isNew && selected != null && selected != currentType) {
                currentType = selected;
                applyTemplate();
            }
        });

        noValue.getStyleClass().add("readonly-field");
        noValue.setMinWidth(120);
        noValue.setAlignment(Pos.CENTER_LEFT);

        HBox row1 = new HBox(16,
                Ui.fieldBox("Voucher Type", typeCombo),
                Ui.fieldBox("Voucher No", noValue),
                Ui.fieldBox("Date", datePicker));
        row1.setAlignment(Pos.BOTTOM_LEFT);

        refField.setMaxWidth(Double.MAX_VALUE);
        narrationField.setMaxWidth(Double.MAX_VALUE);
        VBox refBox = Ui.fieldBox("Reference", refField);
        refBox.setPrefWidth(320);
        VBox narrationBox = Ui.fieldBox("Narration", narrationField);
        HBox.setHgrow(narrationBox, Priority.ALWAYS);
        HBox row2 = new HBox(16, refBox, narrationBox);
        VBox.setMargin(row2, new Insets(0, 0, 4, 0));

        // Lines
        HBox linesHeader = new HBox(6,
                lineHeader("ACCOUNT", W_ACC, Pos.CENTER_LEFT),
                lineHeader("PARTY", W_PARTY, Pos.CENTER_LEFT),
                lineHeader("DUE DATE", W_DUE, Pos.CENTER_LEFT),
                lineHeader("DESCRIPTION", -1, Pos.CENTER_LEFT),
                lineHeader("DEBIT", W_DR, Pos.CENTER_RIGHT),
                lineHeader("CREDIT", W_CR, Pos.CENTER_RIGHT),
                lineHeader("", W_DEL, Pos.CENTER_LEFT));
        linesHeader.setPadding(new Insets(0, 0, 0, 0));

        linesBox.setPadding(new Insets(2));

        ScrollPane linesScroll = new ScrollPane(linesBox);
        linesScroll.setFitToWidth(true);
        linesScroll.setPrefHeight(300);
        linesScroll.setMinHeight(150);
        VBox.setVgrow(linesScroll, Priority.ALWAYS);

        VBox linesPane = new VBox(8, linesHeader, linesScroll);
        linesPane.getStyleClass().add("lines-pane");
        VBox.setVgrow(linesPane, Priority.ALWAYS);

        Button addLine = Ui.secondaryButton("+ Add Line");
        addLine.setOnAction(e -> addRow());

        // Totals
        totalDebit.getStyleClass().add("total-label");
        totalCredit.getStyleClass().add("total-label");
        difference.getStyleClass().add("total-label");
        HBox totals = new HBox(28, totalDebit, totalCredit, difference);
        totals.getStyleClass().add("totals-bar");
        totals.setAlignment(Pos.CENTER_LEFT);

        // Buttons
        Button cancel = Ui.secondaryButton("Cancel");
        cancel.setOnAction(e -> stage.close());
        Button save = Ui.primaryButton(isNew ? "Save Voucher" : "Update Voucher");
        save.setOnAction(e -> save());
        HBox buttons = new HBox(10, addLine, Ui.spacer(), cancel, save);
        buttons.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(12, titleBox, row1, row2, linesPane, totals, buttons);
        root.getStyleClass().add("dialog-root");
        root.setPadding(new Insets(16));

        Scene scene = new Scene(root);
        String css = Ui.stylesheet();
        if (css != null) scene.getStylesheets().add(css);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.S, KeyCombination.CONTROL_DOWN), this::save);
        // Escape closes the dialog
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) stage.close();
        });
        stage.setScene(scene);
    }

    private Label lineHeader(String text, double width, Pos alignment) {
        Label l = new Label(text);
        l.getStyleClass().add("line-header");
        l.setAlignment(alignment);
        l.setMinHeight(20);
        if (width > 0) {
            l.setPrefWidth(width);
            l.setMinWidth(width);
        } else {
            l.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(l, Priority.ALWAYS);
        }
        return l;
    }

    // ------------------------------------------------------------------ templates / loading

    private void applyTemplate() {
        linesBox.getChildren().clear();
        rows.clear();
        noValue.setText(svc.nextVoucherNo(currentType.code));

        LocalDate date = datePicker.getValue() == null ? Ctx.today() : datePicker.getValue();
        Account cash = svc.defaultAccount("cash");
        Account bank = svc.defaultAccount("bank");
        Account ar = svc.defaultAccount("ar");
        Account ap = svc.defaultAccount("ap");
        Account sales = svc.defaultAccount("sales");
        Account purchases = svc.defaultAccount("purchases");

        switch (currentType) {
            case RECEIPT -> {
                addRow().setAccount(cash);
                addRow().setAccount(ar);
            }
            case PAYMENT -> {
                addRow().setAccount(ap);
                addRow().setAccount(cash);
            }
            case CONTRA -> {
                addRow().setAccount(bank);
                addRow().setAccount(cash);
            }
            case SALES -> {
                addRow().setAccount(ar);
                rows.get(0).duePicker.setValue(date.plusDays(30));
                addRow().setAccount(sales);
            }
            case PURCHASE -> {
                addRow().setAccount(purchases);
                LineRow r2 = addRow();
                r2.setAccount(ap);
                r2.duePicker.setValue(date.plusDays(30));
            }
            default -> {
                addRow();
                addRow();
            }
        }
        recalc();
    }

    private void loadExisting() {
        noValue.setText(existing.no());
        datePicker.setValue(existing.date());
        refField.setText(existing.reference());
        narrationField.setText(existing.narration());
        for (VoucherLine l : existing.lines()) {
            LineRow r = addRow();
            r.setAccount(accountById.get(l.accountId()));
            if (l.partyId() != null) {
                Party p = partyById.get(l.partyId());
                r.setParty(p != null ? p.name() : "");
            }
            r.duePicker.setValue(l.dueDate());
            r.descField.setText(l.description());
            if (l.debit() != 0) r.debitField.setText(Nums.fmt(l.debit()));
            if (l.credit() != 0) r.creditField.setText(Nums.fmt(l.credit()));
        }
        recalc();
    }

    private LineRow addRow() {
        LineRow r = new LineRow();
        rows.add(r);
        linesBox.getChildren().add(r.box);
        return r;
    }

    private void removeRow(LineRow r) {
        if (rows.size() <= 1) return;
        rows.remove(r);
        linesBox.getChildren().remove(r.box);
        recalc();
    }

    // ------------------------------------------------------------------ resolve helpers

    private Account resolveAccount(String text) {
        if (text == null) return null;
        String t = text.trim();
        if (t.isEmpty()) return null;
        for (Account a : accounts) {
            if (a.label().equalsIgnoreCase(t) || a.name().equalsIgnoreCase(t) || a.code().equalsIgnoreCase(t)) return a;
        }
        return null;
    }

    private static double safeParse(String s) {
        try {
            return Nums.parse(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void recalc() {
        double dr = 0, cr = 0;
        for (LineRow r : rows) {
            dr += safeParse(r.debitField.getText());
            cr += safeParse(r.creditField.getText());
        }
        dr = Nums.round2(dr);
        cr = Nums.round2(cr);
        totalDebit.setText("Total Debit: " + Ui.money(dr));
        totalCredit.setText("Total Credit: " + Ui.money(cr));
        double diff = Nums.round2(dr - cr);
        if (Math.abs(diff) < 0.005 && dr > 0) {
            difference.setText("Balanced \u2713");
            difference.setStyle("-fx-text-fill: #059669; -fx-font-weight: bold; -fx-font-size: 14px;");
        } else {
            difference.setText("Difference: " + Ui.money(diff));
            boolean zero = Math.abs(diff) < 0.005;
            difference.setStyle(zero
                    ? "-fx-text-fill: #64748b; -fx-font-weight: bold; -fx-font-size: 14px;"
                    : "-fx-text-fill: #dc2626; -fx-font-weight: bold; -fx-font-size: 14px;");
        }
    }

    // ------------------------------------------------------------------ save

    private void save() {
        try {
            LocalDate date = datePicker.getValue();
            if (date == null) {
                Ui.error("Please select a voucher date.");
                return;
            }
            long arId = svc.defaultAccountId("ar");
            long apId = svc.defaultAccountId("ap");

            List<VoucherLine> lines = new ArrayList<>();
            int idx = 0;
            for (LineRow r : rows) {
                idx++;
                String accText = r.accountCombo.getEditor().getText();
                boolean blank = (accText == null || accText.isBlank())
                        && isBlank(r.partyCombo.getEditor().getText())
                        && r.duePicker.getValue() == null
                        && isBlank(r.descField.getText())
                        && isBlank(r.debitField.getText())
                        && isBlank(r.creditField.getText());
                if (blank) continue;

                Account acc = resolveAccount(accText);
                if (acc == null) {
                    throw new IllegalArgumentException("Line " + idx + ": select a valid account. "
                            + "Type part of the account name/code or pick it from the list.");
                }
                double debit, credit;
                try {
                    debit = Nums.parse(r.debitField.getText());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Line " + idx + ": invalid debit amount '" + r.debitField.getText() + "'.");
                }
                try {
                    credit = Nums.parse(r.creditField.getText());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Line " + idx + ": invalid credit amount '" + r.creditField.getText() + "'.");
                }

                Long partyId = null;
                String partyName = r.partyCombo.getEditor().getText();
                if (partyName != null && !partyName.isBlank()) {
                    String defType = acc.id() == arId ? Party.CUSTOMER : acc.id() == apId ? Party.SUPPLIER : Party.BOTH;
                    long pid = svc.findOrCreateParty(partyName, defType);
                    if (pid > 0) partyId = pid;
                }

                lines.add(new VoucherLine(0, idx, acc.id(), partyId, r.duePicker.getValue(),
                        r.descField.getText() == null ? "" : r.descField.getText().trim(), debit, credit));
            }

            Voucher v = new Voucher(
                    isNew ? 0 : existing.id(),
                    isNew ? noValue.getText() : existing.no(),
                    currentType.code,
                    date,
                    refField.getText() == null ? "" : refField.getText().trim(),
                    narrationField.getText() == null ? "" : narrationField.getText().trim(),
                    lines);

            List<String> errors = svc.validate(v);
            if (!errors.isEmpty()) {
                Ui.error(String.join("\n", errors));
                return;
            }
            svc.saveVoucher(v);
            stage.close();
            if (onSaved != null) onSaved.run();
        } catch (IllegalArgumentException ex) {
            Ui.error(ex.getMessage());
        } catch (Exception ex) {
            Ui.error("Could not save the voucher:\n" + ex.getMessage());
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    // ------------------------------------------------------------------ line row

    private class LineRow {
        final HBox box = new HBox(6);
        final ComboBox<Account> accountCombo = new ComboBox<>();
        final ComboBox<String> partyCombo = new ComboBox<>();
        final DatePicker duePicker = Ui.datePicker(null);
        final TextField descField = Ui.input("Description");
        final TextField debitField = Ui.input("0.00");
        final TextField creditField = Ui.input("0.00");
        final Button removeBtn = new Button("\u2715");
        private boolean syncing = false;

        LineRow() {
            // Account picker (editable, search by name or code)
            accountCombo.setItems(FXCollections.observableArrayList(accounts));
            accountCombo.setEditable(true);
            accountCombo.setPrefWidth(W_ACC);
            accountCombo.setMinWidth(W_ACC);
            accountCombo.setPromptText("Select account");
            accountCombo.setVisibleRowCount(14);
            accountCombo.getStyleClass().add("input");
            accountCombo.setConverter(new StringConverter<>() {
                @Override
                public String toString(Account a) {
                    return a == null ? "" : a.label();
                }

                @Override
                public Account fromString(String s) {
                    return resolveAccount(s);
                }
            });

            // Party picker (free text - new parties are created automatically on save)
            partyCombo.setItems(FXCollections.observableArrayList(parties.stream().map(Party::name).toList()));
            partyCombo.setEditable(true);
            partyCombo.setPrefWidth(W_PARTY);
            partyCombo.setMinWidth(W_PARTY);
            partyCombo.setPromptText("Party");
            partyCombo.setVisibleRowCount(12);
            partyCombo.getStyleClass().add("input");

            duePicker.setPrefWidth(W_DUE);
            duePicker.setMinWidth(W_DUE);
            duePicker.setPromptText("Due date");

            descField.setMinWidth(100);
            descField.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(descField, Priority.ALWAYS);

            debitField.setPrefWidth(W_DR);
            debitField.setMinWidth(W_DR);
            debitField.setAlignment(Pos.CENTER_RIGHT);
            creditField.setPrefWidth(W_CR);
            creditField.setMinWidth(W_CR);
            creditField.setAlignment(Pos.CENTER_RIGHT);

            removeBtn.getStyleClass().add("icon-button");
            removeBtn.setPrefWidth(W_DEL);
            removeBtn.setMinWidth(W_DEL);
            removeBtn.setPadding(new Insets(6, 8, 6, 8));
            removeBtn.setTooltip(new Tooltip("Remove this line"));
            removeBtn.setOnAction(e -> removeRow(this));

            // Typing into debit clears credit and vice versa
            debitField.textProperty().addListener((obs, oldV, newV) -> {
                if (!syncing && newV != null && !newV.isBlank()) {
                    syncing = true;
                    creditField.clear();
                    syncing = false;
                }
                recalc();
            });
            creditField.textProperty().addListener((obs, oldV, newV) -> {
                if (!syncing && newV != null && !newV.isBlank()) {
                    syncing = true;
                    debitField.clear();
                    syncing = false;
                }
                recalc();
            });

            box.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().addAll(accountCombo, partyCombo, duePicker, descField, debitField, creditField, removeBtn);
        }

        void setAccount(Account a) {
            accountCombo.setValue(a);
            accountCombo.getEditor().setText(a == null ? "" : a.label());
        }

        void setParty(String name) {
            partyCombo.setValue(name);
            partyCombo.getEditor().setText(name == null ? "" : name);
        }
    }
}
