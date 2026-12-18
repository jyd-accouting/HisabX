package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.model.Account;
import com.example.hisabx.model.FixedAsset;
import com.example.hisabx.model.Reports.AssetRegisterRow;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherLine;
import com.example.hisabx.model.VoucherType;
import com.example.hisabx.service.AccountingService;
import com.example.hisabx.service.AssetService;
import com.example.hisabx.service.AssetService.DepPostResult;
import com.example.hisabx.service.AssetService.DepPreview;
import com.example.hisabx.service.AssetService.DisposalResult;
import com.example.hisabx.util.Nums;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Fixed asset register: add / edit assets, post depreciation and dispose assets. */
public class AssetsView extends VBox implements Refreshable {

    private final AccountingService svc = new AccountingService();
    private final AssetService assets = new AssetService();

    private final TableView<AssetRegisterRow> table = Ui.styledTable();
    private final ObservableList<AssetRegisterRow> data = FXCollections.observableArrayList();
    private final Label footer = new Label();

    public AssetsView() {
        super(14);

        Button newBtn = Ui.primaryButton("+ New Asset");
        newBtn.setOnAction(e -> showAssetDialog(null));
        Button editBtn = Ui.secondaryButton("Edit");
        editBtn.setOnAction(e -> editSelected());
        Button depBtn = Ui.secondaryButton("Post Depreciation");
        depBtn.setOnAction(e -> showDepreciationDialog());
        Button disposeBtn = Ui.secondaryButton("Dispose");
        disposeBtn.setOnAction(e -> disposeSelected());
        Button deleteBtn = Ui.dangerButton("Delete");
        deleteBtn.setOnAction(e -> deleteSelected());

        HBox header = Ui.header("Fixed Assets",
                "Monthly depreciation (straight line or reducing balance) and disposals",
                newBtn, editBtn, depBtn, disposeBtn, deleteBtn);

        table.setItems(data);
        table.getColumns().add(Ui.textCol("Code", r -> r.asset().code(), 65));
        table.getColumns().add(Ui.textCol("Asset Name", r -> r.asset().name(), 170));
        table.getColumns().add(Ui.textCol("Category", r -> r.asset().category(), 120));
        table.getColumns().add(Ui.textCol("Acquired", r -> Ui.date(r.asset().acquisitionDate()), 95));
        table.getColumns().add(Ui.numCol("Cost", r -> r.asset().cost(), 100));
        table.getColumns().add(Ui.numCol("Depreciation", AssetRegisterRow::depreciation, 100));
        table.getColumns().add(Ui.numCol("Book Value", AssetRegisterRow::bookValue, 100));
        table.getColumns().add(Ui.textCol("Method", r -> r.asset().methodLabel(), 135));
        table.getColumns().add(Ui.centerCol("Status", r -> r.asset().disposed()
                ? "Disposed " + Ui.date(r.asset().disposalDate()) : "Active", 150));
        table.setPlaceholder(new Label("No fixed assets yet. Click \u201c+ New Asset\u201d to add one."));
        table.setRowFactory(tv -> {
            TableRow<AssetRegisterRow> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    FixedAsset a = row.getItem().asset();
                    if (a.disposed()) Ui.info("This asset was disposed on " + Ui.date(a.disposalDate()) + " and cannot be edited.");
                    else showAssetDialog(a);
                }
            });
            return row;
        });
        VBox.setVgrow(table, Priority.ALWAYS);

        footer.getStyleClass().add("page-subtitle");
        getChildren().addAll(header, table, footer);
    }

    @Override
    public void refresh() {
        reload();
    }

    private void reload() {
        LocalDate today = Ctx.today();
        List<AssetRegisterRow> rows = assets.register(today);
        data.setAll(rows);
        double cost = 0, dep = 0, nbv = 0;
        int active = 0;
        for (AssetRegisterRow r : rows) {
            cost += r.asset().cost();
            dep += r.depreciation();
            nbv += r.bookValue();
            if (!r.asset().disposed()) active++;
        }
        footer.setText(rows.size() + " asset(s), " + active + " active   \u2022   Cost: " + Ui.curr(cost)
                + "   \u2022   Depreciation posted: " + Ui.curr(dep) + "   \u2022   Book value: " + Ui.curr(nbv)
                + "   (as of " + Ui.date(today) + ")");
    }

    private AssetRegisterRow selected() {
        AssetRegisterRow r = table.getSelectionModel().getSelectedItem();
        if (r == null) Ui.info("Select an asset from the list first.");
        return r;
    }

    private void editSelected() {
        AssetRegisterRow r = selected();
        if (r == null) return;
        if (r.asset().disposed()) {
            Ui.info("This asset was disposed on " + Ui.date(r.asset().disposalDate()) + " and cannot be edited.");
            return;
        }
        showAssetDialog(r.asset());
    }

    private void disposeSelected() {
        AssetRegisterRow r = selected();
        if (r == null) return;
        if (r.asset().disposed()) {
            Ui.info("This asset is already disposed.");
            return;
        }
        showDisposeDialog(r.asset());
    }

    private void deleteSelected() {
        AssetRegisterRow r = selected();
        if (r == null) return;
        if (!Ui.confirm("Delete asset " + r.asset().code() + " - " + r.asset().name() + "?\n\n"
                + "This removes it from the register. Any acquisition journal voucher already posted is not removed.")) return;
        try {
            assets.deleteAsset(r.asset().id());
            reload();
        } catch (IllegalArgumentException ex) {
            Ui.error(ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ asset dialog

    private void showAssetDialog(FixedAsset existing) {
        Stage stage = new Stage();
        stage.initOwner(getScene().getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
        boolean isNew = existing == null;
        stage.setTitle(isNew ? "New Fixed Asset" : "Edit Fixed Asset");

        List<Account> all = svc.accounts(false);
        List<Account> assetAccounts = all.stream().filter(a -> Account.ASSET.equals(a.type()) && !a.cash()).toList();
        List<Account> expenseAccounts = all.stream().filter(a -> Account.EXPENSE.equals(a.type())).toList();

        Label title = new Label(isNew ? "New Fixed Asset" : "Edit Fixed Asset");
        title.getStyleClass().add("dialog-title");

        TextField codeField = Ui.input("e.g. FA-0001");
        codeField.setText(isNew ? assets.nextAssetCode() : existing.code());
        TextField nameField = Ui.input("e.g. Delivery Van");
        ComboBox<String> categoryCombo = Ui.combo(300);
        categoryCombo.setEditable(true);
        categoryCombo.setItems(FXCollections.observableArrayList("Furniture & Fixtures", "Office Equipment",
                "Machinery & Equipment", "Vehicles", "Computer & IT Equipment", "Building", "Other"));
        categoryCombo.setValue("Office Equipment");

        ComboBox<Account> accountCombo = Ui.comboOf(300, assetAccounts);
        ComboBox<Account> accumCombo = Ui.comboOf(300, assetAccounts);
        ComboBox<Account> expenseCombo = Ui.comboOf(300, expenseAccounts);
        DatePicker acqPicker = Ui.datePicker(Ctx.today());
        TextField costField = Ui.input("0.00");
        TextField salvageField = Ui.input("0.00");
        ComboBox<String> methodCombo = Ui.comboOf(300, List.of("Straight Line", "Reducing Balance"));
        methodCombo.setValue("Straight Line");
        TextField lifeField = Ui.input("e.g. 5");
        TextField rateField = Ui.input("e.g. 20");
        TextField notesField = Ui.input("Optional notes");

        CheckBox postAcq = new CheckBox("Also post the acquisition entry  (Dr Asset / Cr):");
        postAcq.setSelected(isNew);
        ComboBox<Account> creditCombo = Ui.comboOf(300, all);
        Account defBank = svc.defaultAccount("bank");
        Account defCash = svc.defaultAccount("cash");
        creditCombo.setValue(defBank != null ? defBank : defCash);

        if (isNew) {
            Account defAsset = assetAccounts.stream().filter(a -> a.code().equals("1510")).findFirst()
                    .orElse(assetAccounts.isEmpty() ? null : assetAccounts.get(0));
            accountCombo.setValue(defAsset);
            Account defAccum = svc.defaultAccount("accum_depr");
            accumCombo.setValue(assetAccounts.stream().filter(a -> defAccum != null && a.id() == defAccum.id()).findFirst()
                    .orElse(assetAccounts.isEmpty() ? null : assetAccounts.get(assetAccounts.size() - 1)));
            Account defExp = svc.defaultAccount("depr_expense");
            expenseCombo.setValue(expenseAccounts.stream().filter(a -> defExp != null && a.id() == defExp.id()).findFirst()
                    .orElse(expenseAccounts.isEmpty() ? null : expenseAccounts.get(0)));
        } else {
            codeField.setText(existing.code());
            nameField.setText(existing.name());
            categoryCombo.setValue(existing.category());
            accountCombo.setValue(findAccount(assetAccounts, existing.accountId()));
            accumCombo.setValue(findAccount(assetAccounts, existing.accumAccountId()));
            expenseCombo.setValue(findAccount(expenseAccounts, existing.expenseAccountId()));
            acqPicker.setValue(existing.acquisitionDate());
            costField.setText(Nums.fmt(existing.cost()));
            salvageField.setText(Nums.fmt(existing.salvage()));
            methodCombo.setValue(existing.straightLine() ? "Straight Line" : "Reducing Balance");
            if (existing.usefulLifeYears() > 0) lifeField.setText(trimNumber(existing.usefulLifeYears()));
            if (existing.ratePercent() > 0) rateField.setText(trimNumber(existing.ratePercent()));
            notesField.setText(existing.notes());
        }

        Runnable syncMethod = () -> {
            boolean sl = "Straight Line".equals(methodCombo.getValue());
            lifeField.setDisable(!sl);
            rateField.setDisable(sl);
        };
        methodCombo.setOnAction(e -> syncMethod.run());
        syncMethod.run();

        postAcq.setDisable(!isNew);
        creditCombo.setDisable(!isNew || !postAcq.isSelected());
        postAcq.selectedProperty().addListener((o, a, b) -> creditCombo.setDisable(!b));

        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(10);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setPercentWidth(50);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setPercentWidth(50);
        grid.getColumnConstraints().addAll(c1, c2);

        int row = 0;
        grid.add(field("Asset Code", codeField), 0, row);
        grid.add(field("Asset Name", nameField), 1, row++);
        grid.add(field("Category", categoryCombo), 0, row);
        grid.add(field("Acquisition Date", acqPicker), 1, row++);
        grid.add(field("Cost", costField), 0, row);
        grid.add(field("Salvage Value", salvageField), 1, row++);
        grid.add(field("Asset Account (Fixed Asset)", accountCombo), 0, row);
        grid.add(field("Accumulated Depreciation Account", accumCombo), 1, row++);
        grid.add(field("Depreciation Expense Account", expenseCombo), 0, row);
        grid.add(field("Method", methodCombo), 1, row++);
        grid.add(field("Useful Life (years) - straight line", lifeField), 0, row);
        grid.add(field("Annual Rate (%) - reducing balance", rateField), 1, row++);
        grid.add(field("Notes", notesField), 0, row++, 2, 1);
        grid.add(postAcq, 0, row++, 2, 1);
        VBox creditBox = field("Credit Account for the acquisition entry", creditCombo);
        grid.add(creditBox, 0, row++, 2, 1);

        Button cancel = Ui.secondaryButton("Cancel");
        cancel.setOnAction(e -> stage.close());
        Button save = Ui.primaryButton(isNew ? "Create Asset" : "Save Changes");
        save.setOnAction(e -> {
            try {
                if (accountCombo.getValue() == null || accumCombo.getValue() == null || expenseCombo.getValue() == null) {
                    throw new IllegalArgumentException("Select the asset, accumulated depreciation and depreciation expense accounts.");
                }
                LocalDate acq = acqPicker.getValue();
                if (acq == null) throw new IllegalArgumentException("Acquisition date is required.");
                String codeText = codeField.getText() == null ? "" : codeField.getText().trim();
                if (codeText.isEmpty()) codeText = assets.nextAssetCode();
                String nameText = nameField.getText() == null ? "" : nameField.getText().trim();
                if (nameText.isEmpty()) throw new IllegalArgumentException("Asset name is required.");
                double cost, salvage, life, rate;
                try {
                    cost = Nums.parse(costField.getText());
                    salvage = Nums.parse(salvageField.getText());
                    life = Nums.parse(lifeField.getText());
                    rate = Nums.parse(rateField.getText());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Cost, salvage value, useful life and rate must be valid positive numbers.");
                }
                boolean sl = "Straight Line".equals(methodCombo.getValue());
                String category = categoryCombo.getEditor().getText() == null ? "" : categoryCombo.getEditor().getText().trim();

                final String fCode = codeText;
                FixedAsset a = new FixedAsset(
                        isNew ? 0 : existing.id(), fCode, nameText, category,
                        accountCombo.getValue().id(), accumCombo.getValue().id(), expenseCombo.getValue().id(),
                        acq, cost, salvage, life, rate,
                        sl ? FixedAsset.STRAIGHT_LINE : FixedAsset.REDUCING_BALANCE,
                        isNew ? FixedAsset.ACTIVE : existing.status(),
                        isNew ? null : existing.disposalDate(),
                        isNew ? 0 : existing.disposalProceeds(),
                        notesField.getText() == null ? "" : notesField.getText().trim());

                svc.tx(c -> {
                    long id = assets.saveAsset(a);
                    if (isNew && postAcq.isSelected()) {
                        Account credit = creditCombo.getValue();
                        if (credit == null) throw new IllegalArgumentException("Select the account to credit for the acquisition entry.");
                        Voucher v = new Voucher(0, null, VoucherType.JOURNAL.code, acq, fCode,
                                "Acquisition of fixed asset: " + nameText + " (" + fCode + ")",
                                List.of(new VoucherLine(0, 1, accountCombo.getValue().id(), null, null,
                                                "Cost of asset acquired", Nums.round2(cost), 0),
                                        new VoucherLine(0, 2, credit.id(), null, null,
                                                "Asset acquisition payment", 0, Nums.round2(cost))));
                        svc.saveVoucher(v);
                    }
                    return id;
                });
                stage.close();
                reload();
            } catch (IllegalArgumentException ex) {
                Ui.error(ex.getMessage());
            } catch (Exception ex) {
                Ui.error("Could not save the asset:\n" + ex.getMessage());
            }
        });

        VBox form = new VBox(14, title, grid, new HBox(10, Ui.spacer(), cancel, save));
        form.getStyleClass().add("dialog-root");
        form.setPadding(new Insets(22));

        Scene scene = new Scene(form, Ui.fitWidth(760), Ui.fitHeight(690));
        String css = Ui.stylesheet();
        if (css != null) scene.getStylesheets().add(css);
        Ui.closeOnEscape(scene, stage);
        stage.setScene(scene);
        stage.setResizable(false);
        stage.showAndWait();
    }

    private static VBox field(String label, Node control) {
        if (control instanceof javafx.scene.layout.Region r) {
            r.setMaxWidth(Double.MAX_VALUE);
        }
        VBox v = new VBox(4, Ui.fieldLabel(label), control);
        GridPane.setHgrow(v, Priority.ALWAYS);
        return v;
    }

    private static Account findAccount(List<Account> list, long id) {
        for (Account a : list) if (a.id() == id) return a;
        return null;
    }

    private static String trimNumber(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) Math.rint(v));
        return String.valueOf(v);
    }

    // ------------------------------------------------------------------ depreciation dialog

    private void showDepreciationDialog() {
        Stage stage = new Stage();
        stage.initOwner(getScene().getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("Post Depreciation");

        Label title = new Label("Post Depreciation");
        title.getStyleClass().add("dialog-title");
        Label note = new Label("Charged monthly from the month of acquisition. Posts one journal: "
                + "Dr Depreciation Expense / Cr Accumulated Depreciation.");
        note.getStyleClass().add("page-subtitle");
        note.setWrapText(true);
        note.setMaxWidth(Double.MAX_VALUE);
        note.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);

        DatePicker asOf = Ui.datePicker(Ctx.today());
        TableView<DepPreview> previewTable = Ui.styledTable();
        previewTable.getColumns().add(Ui.textCol("Asset", p -> p.asset().code() + " - " + p.asset().name(), 230));
        previewTable.getColumns().add(Ui.textCol("Method", p -> p.asset().methodLabel(), 105));
        previewTable.getColumns().add(Ui.numCol("Cost", p -> p.asset().cost(), 100));
        previewTable.getColumns().add(Ui.numCol("Already Posted", DepPreview::posted, 105));
        previewTable.getColumns().add(Ui.numCol("Due To Date", DepPreview::due, 105));
        previewTable.getColumns().add(Ui.numCol("This Posting", DepPreview::posting, 105));
        previewTable.setPrefHeight(280);

        Label totalLabel = Ui.totalLabel("Depreciation to post: 0.00");

        Runnable reloadPreview = () -> {
            LocalDate d = asOf.getValue() == null ? Ctx.today() : asOf.getValue();
            List<DepPreview> list = assets.depreciationPreview(d);
            previewTable.setItems(FXCollections.observableArrayList(list));
            double total = 0;
            for (DepPreview p : list) total += p.posting();
            totalLabel.setText("Depreciation to post: " + Ui.curr(total) + "   (" + list.size() + " asset(s))");
            previewTable.setPlaceholder(new Label("Nothing to post up to " + Ui.date(d) + ". Depreciation is up to date."));
        };
        asOf.valueProperty().addListener((o, a, b) -> reloadPreview.run());
        reloadPreview.run();

        Button cancel = Ui.secondaryButton("Cancel");
        cancel.setOnAction(e -> stage.close());
        Button post = Ui.primaryButton("Post Depreciation");
        post.setOnAction(e -> {
            LocalDate d = asOf.getValue() == null ? Ctx.today() : asOf.getValue();
            List<DepPreview> list = new ArrayList<>(previewTable.getItems());
            if (list.isEmpty()) {
                Ui.info("Nothing to post up to " + Ui.date(d) + ".");
                return;
            }
            double total = 0;
            for (DepPreview p : list) total += p.posting();
            if (!Ui.confirm("Post depreciation of " + Ui.curr(total) + " for " + list.size()
                    + " asset(s) up to " + Ui.date(d) + "?")) return;
            try {
                DepPostResult res = assets.postDepreciation(d);
                if (res.assetCount() == 0) {
                    Ui.info("Nothing to post up to " + Ui.date(d) + ".");
                    return;
                }
                stage.close();
                Ui.info("Depreciation of " + Ui.curr(res.total()) + " posted for " + res.assetCount()
                        + " asset(s).\nJournal voucher: " + res.voucherNo());
                reload();
            } catch (Exception ex) {
                Ui.error("Could not post depreciation:\n" + ex.getMessage());
            }
        });

        VBox body = new VBox(12,
                title, note,
                new HBox(12, Ui.fieldBox("Depreciate up to date", asOf)),
                previewTable, totalLabel,
                new HBox(10, Ui.spacer(), cancel, post));
        body.getStyleClass().add("dialog-root");
        body.setPadding(new Insets(22));
        VBox.setVgrow(previewTable, Priority.ALWAYS);

        Scene scene = new Scene(body, Ui.fitWidth(800), Ui.fitHeight(520));
        String css = Ui.stylesheet();
        if (css != null) scene.getStylesheets().add(css);
        Ui.closeOnEscape(scene, stage);
        stage.setScene(scene);
        stage.showAndWait();
    }

    // ------------------------------------------------------------------ dispose dialog

    private void showDisposeDialog(FixedAsset a) {
        Stage stage = new Stage();
        stage.initOwner(getScene().getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("Dispose Asset");

        Label title = new Label("Dispose Asset");
        title.getStyleClass().add("dialog-title");
        Label info = new Label(a.code() + " - " + a.name() + "   |   Cost: " + Ui.curr(a.cost())
                + "   |   Acquired: " + Ui.date(a.acquisitionDate()));
        info.getStyleClass().add("page-subtitle");

        DatePicker datePicker = Ui.datePicker(Ctx.today());
        TextField proceedsField = Ui.input("0.00");
        ComboBox<Account> proceedsAccount = Ui.comboOf(320, svc.accounts(false));
        Account defBank = svc.defaultAccount("bank");
        Account defCash = svc.defaultAccount("cash");
        proceedsAccount.setValue(defBank != null ? defBank : defCash);

        Label accumLabel = new Label();
        Label nbvLabel = new Label();
        Label gainLabel = Ui.totalLabel("");

        Runnable recalc = () -> {
            LocalDate d = datePicker.getValue() == null ? Ctx.today() : datePicker.getValue();
            double proceeds = 0;
            try {
                proceeds = Nums.parse(proceedsField.getText());
            } catch (NumberFormatException ignored) {
            }
            double posted = assets.postedDepreciation(a.id());
            double due = d.isBefore(a.acquisitionDate()) ? posted : assets.dueThrough(a, d);
            double accum = Nums.round2(Math.max(posted, due));
            double nbv = Nums.round2(a.cost() - accum);
            double gl = Nums.round2(proceeds - nbv);
            accumLabel.setText("Accumulated depreciation at disposal: " + Ui.curr(accum)
                    + (due > posted ? "  (includes " + Ui.curr(due - posted) + " extra depreciation)" : ""));
            nbvLabel.setText("Net book value: " + Ui.curr(nbv));
            if (gl > 0.004) {
                gainLabel.setText("Gain on disposal: " + Ui.curr(gl));
                gainLabel.setStyle("-fx-text-fill: #059669; -fx-font-weight: bold; -fx-font-size: 14px;");
            } else if (gl < -0.004) {
                gainLabel.setText("Loss on disposal: " + Ui.curr(-gl));
                gainLabel.setStyle("-fx-text-fill: #dc2626; -fx-font-weight: bold; -fx-font-size: 14px;");
            } else {
                gainLabel.setText("No gain or loss on disposal");
                gainLabel.setStyle("-fx-text-fill: #475569; -fx-font-weight: bold; -fx-font-size: 14px;");
            }
        };
        datePicker.valueProperty().addListener((o, x, y) -> recalc.run());
        proceedsField.textProperty().addListener((o, x, y) -> recalc.run());
        recalc.run();

        Button cancel = Ui.secondaryButton("Cancel");
        cancel.setOnAction(e -> stage.close());
        Button dispose = Ui.primaryButton("Dispose Asset");
        dispose.setOnAction(e -> {
            try {
                LocalDate d = datePicker.getValue();
                if (d == null) throw new IllegalArgumentException("Disposal date is required.");
                double proceeds;
                try {
                    proceeds = Nums.parse(proceedsField.getText());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Enter a valid disposal proceeds amount.");
                }
                long proceedsAccId = proceeds > 0 && proceedsAccount.getValue() != null ? proceedsAccount.getValue().id() : 0;
                if (proceeds > 0 && proceedsAccId == 0) {
                    throw new IllegalArgumentException("Select the account that receives the disposal proceeds.");
                }
                if (!Ui.confirm("Dispose " + a.code() + " - " + a.name() + " on " + Ui.date(d) + "?\n\n"
                        + "This posts the disposal journal voucher and removes the asset from the books.")) return;
                DisposalResult res = assets.dispose(a.id(), d, proceeds, proceedsAccId);
                stage.close();
                Ui.info("Asset disposed.\nJournal voucher: " + res.voucherNo()
                        + "\nAccumulated depreciation: " + Ui.curr(res.accumulatedDepreciation())
                        + "\nNet book value: " + Ui.curr(res.netBookValue())
                        + (res.gainLoss() >= 0 ? "\nGain: " + Ui.curr(res.gainLoss()) : "\nLoss: " + Ui.curr(-res.gainLoss())));
                reload();
            } catch (IllegalArgumentException ex) {
                Ui.error(ex.getMessage());
            } catch (Exception ex) {
                Ui.error("Could not dispose the asset:\n" + ex.getMessage());
            }
        });

        VBox body = new VBox(12,
                title, info,
                new HBox(14, Ui.fieldBox("Disposal Date", datePicker), Ui.fieldBox("Disposal Proceeds", proceedsField)),
                Ui.fieldBox("Proceeds Received In Account", proceedsAccount),
                Ui.card(accumLabel, nbvLabel, gainLabel),
                new HBox(10, Ui.spacer(), cancel, dispose));
        body.getStyleClass().add("dialog-root");
        body.setPadding(new Insets(22));
        for (Node n : new Node[]{proceedsField}) {
            if (n instanceof javafx.scene.layout.Region r) r.setMaxWidth(Double.MAX_VALUE);
        }
        proceedsAccount.setMaxWidth(Double.MAX_VALUE);

        Scene scene = new Scene(body, Ui.fitWidth(600), Ui.fitHeight(400));
        String css = Ui.stylesheet();
        if (css != null) scene.getStylesheets().add(css);
        Ui.closeOnEscape(scene, stage);
        stage.setScene(scene);
        stage.setResizable(false);
        stage.showAndWait();
    }
}
