package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.model.Account;
import com.example.hisabx.service.AccountingService;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Chart of accounts: view, filter, add, edit and delete ledger accounts. */
public class AccountsView extends VBox implements Refreshable {

    private final AccountingService svc = new AccountingService();

    private final ComboBox<String> typeFilter = Ui.combo(150);
    private final TextField searchField = Ui.input("Search code, name or group...");
    private final TableView<Row> table = Ui.styledTable();
    private final ObservableList<Row> data = FXCollections.observableArrayList();
    private final Label footer = new Label();

    private record Row(Account account, double balance) {
    }

    private static final String[] TYPE_LABELS = {"Asset", "Liability", "Equity", "Income", "Expense"};
    private static final String[] TYPE_CODES = {Account.ASSET, Account.LIABILITY, Account.EQUITY, Account.INCOME, Account.EXPENSE};

    public AccountsView() {
        super(14);

        Button newBtn = Ui.primaryButton("+ New Account");
        newBtn.setOnAction(e -> showDialog(null));
        Button editBtn = Ui.secondaryButton("Edit");
        editBtn.setOnAction(e -> editSelected());
        Button deleteBtn = Ui.dangerButton("Delete");
        deleteBtn.setOnAction(e -> deleteSelected());

        HBox header = Ui.header("Chart of Accounts",
                "Your ledger accounts. System accounts (Cash, Bank, Receivables, Payables, Capital) are protected.",
                newBtn, editBtn, deleteBtn);

        List<String> filters = new ArrayList<>();
        filters.add("All Types");
        filters.addAll(List.of(TYPE_LABELS));
        typeFilter.setItems(FXCollections.observableArrayList(filters));
        typeFilter.setValue("All Types");
        typeFilter.setOnAction(e -> reload());

        searchField.setPrefWidth(260);
        searchField.textProperty().addListener((o, a, b) -> reload());

        var filterRow = Ui.flowBar(14, 8, Ui.fieldBox("Type", typeFilter), Ui.fieldBox("Search", searchField));
        VBox filterCard = new VBox(filterRow);
        filterCard.getStyleClass().add("card");
        filterCard.setPadding(new Insets(12, 16, 12, 16));

        table.setItems(data);
        table.getColumns().add(Ui.textCol("Code", r -> r.account().code(), 85));
        table.getColumns().add(Ui.textCol("Account Name", r -> r.account().name(), 280));
        table.getColumns().add(Ui.textCol("Type", r -> r.account().typeLabel(), 95));
        table.getColumns().add(Ui.textCol("Group", r -> r.account().group(), 190));
        table.getColumns().add(Ui.centerCol("Cash / Bank", r -> r.account().cash() ? "Yes" : "", 85));
        table.getColumns().add(Ui.numCol("Balance (today)", Row::balance, 140));
        table.setRowFactory(tv -> {
            TableRow<Row> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) showDialog(row.getItem().account());
            });
            return row;
        });
        VBox.setVgrow(table, Priority.ALWAYS);

        footer.getStyleClass().add("page-subtitle");
        getChildren().addAll(header, filterCard, table, footer);
    }

    @Override
    public void refresh() {
        reload();
    }

    private void reload() {
        String type = null;
        String sel = typeFilter.getValue();
        if (sel != null && !sel.equals("All Types")) {
            for (int i = 0; i < TYPE_LABELS.length; i++) {
                if (TYPE_LABELS[i].equals(sel)) type = TYPE_CODES[i];
            }
        }
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
        LocalDate today = Ctx.today();
        List<Row> rows = new ArrayList<>();
        double totalDebitSide = 0;
        for (Account a : svc.accounts(true)) {
            if (type != null && !type.equals(a.type())) continue;
            if (!q.isEmpty() && !(a.code().toLowerCase().contains(q) || a.name().toLowerCase().contains(q)
                    || a.group().toLowerCase().contains(q))) continue;
            double bal = svc.accountNaturalBalance(a, today);
            rows.add(new Row(a, bal));
            totalDebitSide += bal;
        }
        data.setAll(rows);
        footer.setText(rows.size() + " account(s)   \u2022   Balances shown as of " + Ui.date(today)
                + " on each account's normal side.");
    }

    private void editSelected() {
        Row r = table.getSelectionModel().getSelectedItem();
        if (r == null) {
            Ui.info("Select an account from the list first.");
            return;
        }
        showDialog(r.account());
    }

    private void deleteSelected() {
        Row r = table.getSelectionModel().getSelectedItem();
        if (r == null) {
            Ui.info("Select an account from the list first.");
            return;
        }
        Account a = r.account();
        if (!Ui.confirm("Delete account " + a.code() + " - " + a.name() + "?")) return;
        try {
            svc.deleteAccount(a.id());
            reload();
        } catch (IllegalArgumentException ex) {
            Ui.error(ex.getMessage());
        }
    }

    private void showDialog(Account existing) {
        Stage stage = new Stage();
        stage.initOwner(getScene().getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
        boolean isNew = existing == null;
        stage.setTitle(isNew ? "New Account" : "Edit Account");

        Label title = new Label(isNew ? "New Account" : "Edit Account");
        title.getStyleClass().add("dialog-title");

        TextField codeField = Ui.input("e.g. 6100");
        TextField nameField = Ui.input("Account name");
        ComboBox<String> typeCombo = Ui.combo(220);
        typeCombo.setItems(FXCollections.observableArrayList(TYPE_LABELS));
        ComboBox<String> groupCombo = Ui.combo(220);
        groupCombo.setEditable(true);
        Set<String> groups = new LinkedHashSet<>();
        for (Account a : svc.accounts(true)) groups.add(a.group());
        groupCombo.setItems(FXCollections.observableArrayList(groups));
        CheckBox cashCheck = new CheckBox("Cash or bank account (included in Cash Flow statement)");
        CheckBox activeCheck = new CheckBox("Active");
        activeCheck.setSelected(true);

        if (!isNew) {
            codeField.setText(existing.code());
            nameField.setText(existing.name());
            typeCombo.setValue(existing.typeLabel());
            groupCombo.setValue(existing.group());
            cashCheck.setSelected(existing.cash());
            activeCheck.setSelected(existing.active());
            activeCheck.setDisable(existing.system());
            if (existing.system()) {
                codeField.setDisable(true);
                typeCombo.setDisable(true);
            }
        } else {
            typeCombo.setValue("Expense");
        }

        Button cancel = Ui.secondaryButton("Cancel");
        cancel.setOnAction(e -> stage.close());
        Button save = Ui.primaryButton(isNew ? "Create Account" : "Save Changes");
        save.setOnAction(e -> {
            try {
                String typeCode = Account.EXPENSE;
                String sel = typeCombo.getValue();
                for (int i = 0; i < TYPE_LABELS.length; i++) {
                    if (TYPE_LABELS[i].equals(sel)) typeCode = TYPE_CODES[i];
                }
                Account a = new Account(
                        isNew ? 0 : existing.id(),
                        codeField.getText(),
                        nameField.getText(),
                        typeCode,
                        groupCombo.getEditor().getText(),
                        cashCheck.isSelected(),
                        isNew ? false : existing.system(),
                        activeCheck.isSelected());
                svc.saveAccount(a);
                stage.close();
                reload();
            } catch (IllegalArgumentException ex) {
                Ui.error(ex.getMessage());
            } catch (Exception ex) {
                Ui.error("Could not save the account:\n" + ex.getMessage());
            }
        });

        VBox form = new VBox(12,
                title,
                Ui.fieldBox("Account Code", codeField),
                Ui.fieldBox("Account Name", nameField),
                new HBox(14, Ui.fieldBox("Type", typeCombo), Ui.fieldBox("Group", groupCombo)),
                cashCheck,
                activeCheck,
                new HBox(10, Ui.spacer(), cancel, save));
        form.getStyleClass().add("dialog-root");
        form.setPadding(new Insets(22));

        Scene scene = new Scene(form, Ui.fitWidth(520), Ui.fitHeight(430));
        String css = Ui.stylesheet();
        if (css != null) scene.getStylesheets().add(css);
        Ui.closeOnEscape(scene, stage);
        stage.setScene(scene);
        stage.setResizable(false);
        stage.showAndWait();
    }
}
