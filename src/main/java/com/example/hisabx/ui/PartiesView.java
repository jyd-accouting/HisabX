package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.model.Party;
import com.example.hisabx.service.AccountingService;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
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
import java.util.List;
import java.util.Map;

/** Customers and suppliers with their receivable / payable balances. */
public class PartiesView extends VBox implements Refreshable {

    private final AccountingService svc = new AccountingService();

    private final ComboBox<String> typeFilter = Ui.combo(170);
    private final TextField searchField = Ui.input("Search name, phone or email...");
    private final TableView<Row> table = Ui.styledTable();
    private final ObservableList<Row> data = FXCollections.observableArrayList();
    private final Label footer = new Label();

    private record Row(Party party, double receivable, double payable) {
    }

    private static final String[] TYPE_LABELS = {"Customer", "Supplier", "Customer & Supplier"};
    private static final String[] TYPE_CODES = {Party.CUSTOMER, Party.SUPPLIER, Party.BOTH};

    public PartiesView() {
        super(14);

        Button newBtn = Ui.primaryButton("+ New Party");
        newBtn.setOnAction(e -> showDialog(null));
        Button editBtn = Ui.secondaryButton("Edit");
        editBtn.setOnAction(e -> editSelected());
        Button deleteBtn = Ui.dangerButton("Delete");
        deleteBtn.setOnAction(e -> deleteSelected());

        HBox header = Ui.header("Parties",
                "Customers and suppliers. Receivable and payable balances come from the vouchers.",
                newBtn, editBtn, deleteBtn);

        List<String> filters = new ArrayList<>();
        filters.add("All Parties");
        filters.addAll(List.of(TYPE_LABELS));
        typeFilter.setItems(FXCollections.observableArrayList(filters));
        typeFilter.setValue("All Parties");
        typeFilter.setOnAction(e -> reload());

        searchField.setPrefWidth(240);
        searchField.textProperty().addListener((o, a, b) -> reload());

        var filterRow = Ui.flowBar(14, 8, Ui.fieldBox("Type", typeFilter), Ui.fieldBox("Search", searchField));
        VBox filterCard = new VBox(filterRow);
        filterCard.getStyleClass().add("card");
        filterCard.setPadding(new Insets(12, 16, 12, 16));

        table.setItems(data);
        table.getColumns().add(Ui.textCol("Party Name", r -> r.party().name(), 250));
        table.getColumns().add(Ui.textCol("Type", r -> r.party().typeLabel(), 150));
        table.getColumns().add(Ui.textCol("Phone", r -> r.party().phone(), 125));
        table.getColumns().add(Ui.textCol("Email", r -> r.party().email(), 170));
        table.getColumns().add(Ui.numCol("Receivable", Row::receivable, 125));
        table.getColumns().add(Ui.numCol("Payable", Row::payable, 125));
        table.setPlaceholder(new Label("No parties yet. Add customers and suppliers, or simply type a new party name on a voucher."));
        table.setRowFactory(tv -> {
            TableRow<Row> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) showDialog(row.getItem().party());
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
        String typeCode = null;
        String sel = typeFilter.getValue();
        if (sel != null && !sel.equals("All Parties")) {
            for (int i = 0; i < TYPE_LABELS.length; i++) {
                if (TYPE_LABELS[i].equals(sel)) typeCode = TYPE_CODES[i];
            }
        }
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
        LocalDate today = Ctx.today();
        Map<Long, double[]> balances = svc.partyBalances(today);

        List<Row> rows = new ArrayList<>();
        double totalAr = 0, totalAp = 0;
        for (Party p : svc.parties(true)) {
            if (typeCode != null && !typeCode.equals(p.type())) continue;
            if (!q.isEmpty() && !(p.name().toLowerCase().contains(q) || p.phone().toLowerCase().contains(q)
                    || p.email().toLowerCase().contains(q))) continue;
            double[] b = balances.getOrDefault(p.id(), new double[]{0, 0});
            rows.add(new Row(p, b[0], b[1]));
            totalAr += b[0];
            totalAp += b[1];
        }
        data.setAll(rows);
        footer.setText(rows.size() + " part" + (rows.size() == 1 ? "y" : "ies")
                + "   \u2022   Receivable: " + Ui.curr(totalAr) + "   \u2022   Payable: " + Ui.curr(totalAp));
    }

    private void editSelected() {
        Row r = table.getSelectionModel().getSelectedItem();
        if (r == null) {
            Ui.info("Select a party from the list first.");
            return;
        }
        showDialog(r.party());
    }

    private void deleteSelected() {
        Row r = table.getSelectionModel().getSelectedItem();
        if (r == null) {
            Ui.info("Select a party from the list first.");
            return;
        }
        Party p = r.party();
        if (!Ui.confirm("Delete party \"" + p.name() + "\"?")) return;
        try {
            svc.deleteParty(p.id());
            reload();
        } catch (IllegalArgumentException ex) {
            Ui.error(ex.getMessage());
        }
    }

    private void showDialog(Party existing) {
        Stage stage = new Stage();
        stage.initOwner(getScene().getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
        boolean isNew = existing == null;
        stage.setTitle(isNew ? "New Party" : "Edit Party");

        Label title = new Label(isNew ? "New Party" : "Edit Party");
        title.getStyleClass().add("dialog-title");

        TextField nameField = Ui.input("Party name");
        TextField phoneField = Ui.input("Phone");
        TextField emailField = Ui.input("Email");
        TextField addressField = Ui.input("Address");
        ComboBox<String> typeCombo = Ui.combo(220);
        typeCombo.setItems(FXCollections.observableArrayList(TYPE_LABELS));
        typeCombo.setValue(TYPE_LABELS[0]);

        if (!isNew) {
            nameField.setText(existing.name());
            phoneField.setText(existing.phone());
            emailField.setText(existing.email());
            addressField.setText(existing.address());
            for (int i = 0; i < TYPE_CODES.length; i++) {
                if (TYPE_CODES[i].equals(existing.type())) typeCombo.setValue(TYPE_LABELS[i]);
            }
        }

        Button cancel = Ui.secondaryButton("Cancel");
        cancel.setOnAction(e -> stage.close());
        Button save = Ui.primaryButton(isNew ? "Create Party" : "Save Changes");
        save.setOnAction(e -> {
            try {
                String typeCode = Party.CUSTOMER;
                for (int i = 0; i < TYPE_LABELS.length; i++) {
                    if (TYPE_LABELS[i].equals(typeCombo.getValue())) typeCode = TYPE_CODES[i];
                }
                Party p = new Party(
                        isNew ? 0 : existing.id(),
                        nameField.getText(),
                        typeCode,
                        phoneField.getText().trim(),
                        emailField.getText().trim(),
                        addressField.getText().trim(),
                        isNew || existing.active());
                svc.saveParty(p);
                stage.close();
                reload();
            } catch (IllegalArgumentException ex) {
                Ui.error(ex.getMessage());
            } catch (Exception ex) {
                Ui.error("Could not save the party:\n" + ex.getMessage());
            }
        });

        VBox form = new VBox(12,
                title,
                Ui.fieldBox("Party Name", nameField),
                Ui.fieldBox("Type", typeCombo),
                new HBox(14, Ui.fieldBox("Phone", phoneField), Ui.fieldBox("Email", emailField)),
                Ui.fieldBox("Address", addressField),
                new HBox(10, Ui.spacer(), cancel, save));
        form.getStyleClass().add("dialog-root");
        form.setPadding(new Insets(22));

        Scene scene = new Scene(form, Ui.fitWidth(540), Ui.fitHeight(440));
        String css = Ui.stylesheet();
        if (css != null) scene.getStylesheets().add(css);
        Ui.closeOnEscape(scene, stage);
        stage.setScene(scene);
        stage.setResizable(false);
        stage.showAndWait();
    }
}
