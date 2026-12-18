package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.model.VoucherType;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.LinkedHashMap;
import java.util.Map;

/** Main window layout: dark navigation sidebar on the left, the active view on the right. */
public class MainShell extends BorderPane {

    private final Stage stage;
    private final StackPane content = new StackPane();
    private final Map<String, Node> views = new LinkedHashMap<>();
    private final Map<String, Button> navButtons = new LinkedHashMap<>();
    private final Label companyLabel = new Label();
    private String currentKey = "";

    public MainShell(Stage stage) {
        this.stage = stage;
        getStyleClass().add("shell");
        content.setPadding(new Insets(18, 20, 16, 20));
        register("Dashboard", new DashboardView(this));
        register("Vouchers", new VouchersView(this));
        register("Accounts", new AccountsView());
        register("Parties", new PartiesView());
        register("Assets", new AssetsView());
        register("Reports", new ReportsView());
        register("Settings", new SettingsView(this));
        setLeft(buildSidebar());
        setCenter(content);
        show("Dashboard");
    }

    private void register(String key, Node view) {
        views.put(key, view);
        view.setVisible(false);
        view.setManaged(false);
        content.getChildren().add(view);
    }

    private VBox buildSidebar() {
        VBox sidebar = new VBox(2);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(205);
        sidebar.setMinWidth(205);

        Label brand = new Label("HisabX");
        brand.getStyleClass().add("brand-title");
        Label tag = new Label("Simple Accounting");
        tag.getStyleClass().add("brand-sub");
        VBox brandBox = new VBox(2, brand, tag);
        brandBox.setPadding(new Insets(24, 18, 20, 22));

        Region sep = new Region();
        sep.getStyleClass().add("sidebar-sep");
        VBox.setMargin(sep, new Insets(0, 16, 10, 16));

        Label section = new Label("BOOKKEEPING");
        section.getStyleClass().add("sidebar-section");

        String[][] items = {
                {"Dashboard", "Dashboard"},
                {"Vouchers", "Vouchers"},
                {"Accounts", "Chart of Accounts"},
                {"Parties", "Parties"},
                {"Assets", "Fixed Assets"},
                {"Reports", "Reports"},
                {"Settings", "Settings"}
        };

        sidebar.getChildren().addAll(brandBox, sep, section);
        for (String[] item : items) {
            Button b = new Button(item[1]);
            b.getStyleClass().add("nav-button");
            b.setMaxWidth(Double.MAX_VALUE);
            b.setAlignment(Pos.CENTER_LEFT);
            VBox.setMargin(b, new Insets(0, 12, 2, 12));
            b.setOnAction(e -> show(item[0]));
            navButtons.put(item[0], b);
            sidebar.getChildren().add(b);
        }

        Region grow = new Region();
        VBox.setVgrow(grow, Priority.ALWAYS);
        companyLabel.getStyleClass().add("sidebar-footer");
        companyLabel.setWrapText(true);
        companyLabel.setPadding(new Insets(12, 20, 18, 22));
        companyLabel.setText(Ctx.companyName());
        sidebar.getChildren().addAll(grow, companyLabel);
        return sidebar;
    }

    public void show(String key) {
        currentKey = key;
        for (Map.Entry<String, Node> e : views.entrySet()) {
            boolean sel = e.getKey().equals(key);
            e.getValue().setVisible(sel);
            e.getValue().setManaged(sel);
        }
        navButtons.forEach((k, b) -> {
            b.getStyleClass().remove("nav-button-active");
            if (k.equals(key)) b.getStyleClass().add("nav-button-active");
        });
        Node view = views.get(key);
        if (view instanceof Refreshable r) r.refresh();
        refreshChrome();
    }

    /** Refreshes the window title and the company name shown at the bottom of the sidebar. */
    public void refreshChrome() {
        companyLabel.setText(Ctx.companyName());
        stage.setTitle("HisabX \u2014 " + Ctx.companyName());
    }

    public Stage stage() {
        return stage;
    }

    public Window window() {
        return stage;
    }

    public VouchersView vouchersView() {
        return (VouchersView) views.get("Vouchers");
    }

    /** Access to a registered view by navigation key (Dashboard, Vouchers, Accounts, ...). */
    public Node view(String key) {
        return views.get(key);
    }

    /** Navigates to the vouchers list and opens a blank voucher of the given type. */
    public void newVoucher(VoucherType type) {
        show("Vouchers");
        vouchersView().newVoucher(type);
    }

    /** Navigates to the vouchers list and opens the given voucher for editing. */
    public void openVoucher(long voucherId) {
        show("Vouchers");
        vouchersView().openVoucher(voucherId);
    }
}
