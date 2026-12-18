package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.db.Database;
import com.example.hisabx.model.Account;
import com.example.hisabx.service.AccountingService;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.awt.Desktop;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Company profile, default accounts for automatic postings, and database backup. */
public class SettingsView extends VBox implements Refreshable {

    private final MainShell shell;
    private final AccountingService svc = new AccountingService();

    private final TextField nameField = Ui.input("Company name");
    private final TextField addressField = Ui.input("Address");
    private final TextField phoneField = Ui.input("Phone");
    private final TextField emailField = Ui.input("Email");
    private final TextField currencyField = Ui.input("e.g. \u09F3 or $");
    private final ComboBox<String> fyCombo = Ui.combo(220);

    private static final String[][] ROLES = {
            {"cash", "Cash Account"},
            {"bank", "Bank Account"},
            {"ar", "Accounts Receivable"},
            {"ap", "Accounts Payable"},
            {"sales", "Sales Account"},
            {"purchases", "Purchase Account"},
            {"depr_expense", "Depreciation Expense"},
            {"accum_depr", "Accumulated Depreciation"},
            {"gain_disposal", "Gain on Disposal of Assets"},
            {"loss_disposal", "Loss on Disposal of Assets"},
            {"retained_earnings", "Retained Earnings"}
    };

    private static final String[] MONTHS = {"January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"};

    private final Map<String, ComboBox<Account>> defaultCombos = new LinkedHashMap<>();
    private final Label dbPathLabel = new Label();

    public SettingsView(MainShell shell) {
        super(14);
        this.shell = shell;

        HBox header = Ui.header("Settings",
                "Company details, default accounts used by automatic entries, and database backup");

        // ---- Company profile ----
        GridPane companyGrid = twoColumnGrid();
        companyGrid.add(field("Company Name", nameField), 0, 0);
        companyGrid.add(field("Currency Symbol", currencyField), 1, 0);
        companyGrid.add(field("Phone", phoneField), 0, 1);
        companyGrid.add(field("Email", emailField), 1, 1);
        companyGrid.add(field("Address", addressField), 0, 2);
        companyGrid.add(field("Fiscal Year Starts In", fyCombo), 1, 2);
        fyCombo.setItems(FXCollections.observableArrayList(MONTHS));
        fyCombo.setMaxWidth(Double.MAX_VALUE);

        Button saveCompany = Ui.primaryButton("Save Company Profile");
        saveCompany.setOnAction(e -> saveCompany());

        VBox companyCard = Ui.card(Ui.cardTitle("Company Profile"), companyGrid,
                new HBox(saveCompany));

        // ---- Default accounts ----
        GridPane accountsGrid = twoColumnGrid();
        for (int i = 0; i < ROLES.length; i++) {
            ComboBox<Account> cb = Ui.comboOf(300, List.of());
            cb.setMaxWidth(Double.MAX_VALUE);
            defaultCombos.put(ROLES[i][0], cb);
            accountsGrid.add(field(ROLES[i][1], cb), i % 2, i / 2);
        }
        Button saveDefaults = Ui.primaryButton("Save Default Accounts");
        saveDefaults.setOnAction(e -> saveDefaults());
        Label defaultsNote = new Label("These accounts are used when HisabX posts entries automatically "
                + "(depreciation, asset disposals) and when pre-filling new vouchers. "
                + "Receivables and Payables are the control accounts that drive the aging schedules.");
        defaultsNote.getStyleClass().add("page-subtitle");
        defaultsNote.setWrapText(true);
        VBox accountsCard = Ui.card(Ui.cardTitle("Default Accounts"), defaultsNote, accountsGrid, new HBox(saveDefaults));

        // ---- Data & backup ----
        dbPathLabel.setWrapText(true);
        dbPathLabel.setStyle("-fx-text-fill: #334155; -fx-font-weight: bold;");
        Button backupBtn = Ui.secondaryButton("Backup Database...");
        backupBtn.setOnAction(e -> backup());
        Button openFolderBtn = Ui.secondaryButton("Open Data Folder");
        openFolderBtn.setOnAction(e -> openDataFolder());
        Label dataNote = new Label("All data is stored in a single SQLite database file on this computer. "
                + "Use Backup to create a safe copy you can keep on a USB drive or cloud folder.");
        dataNote.getStyleClass().add("page-subtitle");
        dataNote.setWrapText(true);
        VBox dataCard = Ui.card(Ui.cardTitle("Data & Backup"),
                new Label("Database file:"), dbPathLabel, dataNote, new HBox(10, backupBtn, openFolderBtn));

        VBox content = new VBox(16, companyCard, accountsCard, dataCard);
        content.setPadding(new Insets(0, 8, 10, 0));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().addAll(header, scroll);
    }

    private static GridPane twoColumnGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(10);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setPercentWidth(50);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setPercentWidth(50);
        grid.getColumnConstraints().addAll(c1, c2);
        return grid;
    }

    private static VBox field(String label, Node control) {
        if (control instanceof javafx.scene.layout.Region r) r.setMaxWidth(Double.MAX_VALUE);
        VBox v = new VBox(4, Ui.fieldLabel(label), control);
        GridPane.setHgrow(v, Priority.ALWAYS);
        return v;
    }

    @Override
    public void refresh() {
        nameField.setText(svc.setting("company.name", "My Company"));
        addressField.setText(svc.setting("company.address", ""));
        phoneField.setText(svc.setting("company.phone", ""));
        emailField.setText(svc.setting("company.email", ""));
        currencyField.setText(svc.setting("currency.symbol", "\u09F3"));
        int fy = Ctx.fyStartMonth();
        fyCombo.getSelectionModel().select(fy - 1);

        List<Account> accounts = svc.accounts(false);
        for (String[] role : ROLES) {
            ComboBox<Account> cb = defaultCombos.get(role[0]);
            cb.setItems(FXCollections.observableArrayList(accounts));
            long id = svc.defaultAccountId(role[0]);
            Account selected = null;
            for (Account a : accounts) if (a.id() == id) selected = a;
            cb.setValue(selected);
        }
        dbPathLabel.setText(Database.path());
    }

    private void saveCompany() {
        svc.setSetting("company.name", nameField.getText() == null ? "" : nameField.getText().trim());
        svc.setSetting("company.address", addressField.getText() == null ? "" : addressField.getText().trim());
        svc.setSetting("company.phone", phoneField.getText() == null ? "" : phoneField.getText().trim());
        svc.setSetting("company.email", emailField.getText() == null ? "" : emailField.getText().trim());
        svc.setSetting("currency.symbol", currencyField.getText() == null ? "" : currencyField.getText().trim());
        int month = fyCombo.getSelectionModel().getSelectedIndex() + 1;
        if (month < 1 || month > 12) month = 1;
        svc.setSetting("fy.start.month", String.valueOf(month));
        Ctx.reload();
        shell.refreshChrome();
        Ui.info("Company profile saved.");
    }

    private void saveDefaults() {
        for (String[] role : ROLES) {
            ComboBox<Account> cb = defaultCombos.get(role[0]);
            Account a = cb.getValue();
            if (a == null) {
                Ui.error("Select an account for: " + role[1]);
                cb.requestFocus();
                return;
            }
        }
        for (String[] role : ROLES) {
            Account a = defaultCombos.get(role[0]).getValue();
            svc.setSetting("default." + role[0] + ".account_id", String.valueOf(a.id()));
        }
        Ui.info("Default accounts saved.");
    }

    private void backup() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Backup Database");
        fc.setInitialFileName("hisabx-backup-" + LocalDate.now() + ".db");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("SQLite database (*.db)", "*.db"));
        File file = fc.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (file == null) return;
        try {
            Path dest = file.toPath();
            if (Files.exists(dest)) {
                if (!Ui.confirm("The file already exists:\n" + dest + "\n\nOverwrite it?")) return;
                Files.delete(dest);
            }
            Database.backup(dest.toString());
            Ui.info("Backup created:\n" + dest.toAbsolutePath());
        } catch (Exception e) {
            Ui.error("Backup failed:\n" + e.getMessage());
        }
    }

    private void openDataFolder() {
        try {
            Path p = Path.of(Database.path()).toAbsolutePath();
            Path dir = p.getParent() != null ? p.getParent() : p;
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir.toFile());
            } else {
                Ui.info("Data folder:\n" + dir);
            }
        } catch (Exception e) {
            Ui.error("Could not open the data folder:\n" + e.getMessage());
        }
    }
}
