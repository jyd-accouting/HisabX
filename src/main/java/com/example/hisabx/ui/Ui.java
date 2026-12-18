package com.example.hisabx.ui;

import com.example.hisabx.Ctx;
import com.example.hisabx.util.Nums;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Screen;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.io.BufferedWriter;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/** Shared UI helpers: formatting, styling, common controls, tables, dialogs and CSV export. */
public final class Ui {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DATE_PARSE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private Ui() {
    }

    /** External form of the application stylesheet, or null if it is missing. */
    public static String stylesheet() {
        var url = Ui.class.getResource("/com/example/hisabx/styles.css");
        return url == null ? null : url.toExternalForm();
    }

    /** Lets the user close a dialog window with the Escape key. */
    public static void closeOnEscape(javafx.scene.Scene scene, javafx.stage.Stage stage) {
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) stage.close();
        });
    }

    /** Usable screen width in JavaFX layout units. */
    public static double logicalScreenWidth() {
        return Screen.getPrimary().getVisualBounds().getWidth();
    }

    /** Usable screen height in JavaFX layout units. */
    public static double logicalScreenHeight() {
        return Screen.getPrimary().getVisualBounds().getHeight();
    }

    /** Clamps a preferred window width so it always fits on the current screen. */
    public static double fitWidth(double preferred) {
        return Math.max(360, Math.min(preferred, logicalScreenWidth() - 20));
    }

    /** Clamps a preferred window height so it always fits on the current screen. */
    public static double fitHeight(double preferred) {
        return Math.max(300, Math.min(preferred, logicalScreenHeight() - 70));
    }

    // ------------------------------------------------------------------ formatting

    public static String money(double v) {
        return Nums.fmt(v);
    }

    public static String curr(double v) {
        double r = Nums.round2(v);
        String sign = r < 0 ? "-" : "";
        return sign + Ctx.currency() + " " + Nums.fmt(Math.abs(r));
    }

    public static String date(LocalDate d) {
        return d == null ? "" : d.format(DATE_FMT);
    }

    public static String dateIso(LocalDate d) {
        return d == null ? "" : d.toString();
    }

    // ------------------------------------------------------------------ small widgets

    public static Label pageTitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("page-title");
        l.setMinWidth(0);
        return l;
    }

    public static Label pageSubtitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("page-subtitle");
        l.setMinWidth(0);
        return l;
    }

    public static Label cardTitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("card-title");
        return l;
    }

    public static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("field-label");
        return l;
    }

    public static Label totalLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("total-label");
        return l;
    }

    public static TextField input(String prompt) {
        TextField t = new TextField();
        t.setPromptText(prompt);
        t.getStyleClass().add("input");
        return t;
    }

    public static DatePicker datePicker(LocalDate value) {
        DatePicker dp = new DatePicker(value);
        dp.setEditable(false);
        dp.setPrefWidth(150);
        dp.getStyleClass().add("input");
        dp.setConverter(new StringConverter<>() {
            @Override
            public String toString(LocalDate d) {
                return d == null ? "" : d.format(DATE_FMT);
            }

            @Override
            public LocalDate fromString(String s) {
                if (s == null || s.isBlank()) return null;
                try {
                    return LocalDate.parse(s.trim(), DATE_PARSE_FMT);
                } catch (DateTimeParseException e) {
                    try {
                        return LocalDate.parse(s.trim());
                    } catch (DateTimeParseException e2) {
                        return null;
                    }
                }
            }
        });
        return dp;
    }

    public static <T> ComboBox<T> combo(double prefWidth) {
        ComboBox<T> cb = new ComboBox<>();
        cb.setPrefWidth(prefWidth);
        cb.getStyleClass().add("input");
        return cb;
    }

    public static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    public static HBox hbox(double spacing, Node... nodes) {
        HBox h = new HBox(spacing, nodes);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    public static VBox vbox(double spacing, Node... nodes) {
        return new VBox(spacing, nodes);
    }

    public static VBox card(Node... children) {
        VBox v = new VBox(10, children);
        v.getStyleClass().add("card");
        return v;
    }

    public static VBox fieldBox(String label, Node control) {
        VBox v = new VBox(4, fieldLabel(label), control);
        return v;
    }

    public static HBox header(String title, String subtitle, Node... actions) {
        VBox left = new VBox(2, pageTitle(title), pageSubtitle(subtitle));
        left.setMinWidth(0);
        HBox box = new HBox(10);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().addAll(left, spacer());
        for (Node action : actions) {
            // Action buttons keep their natural size; only the subtitle shrinks on narrow windows
            if (action instanceof Region r) r.setMinWidth(Region.USE_PREF_SIZE);
        }
        box.getChildren().addAll(actions);
        return box;
    }

    public static Button button(String text, String styleClass) {
        Button b = new Button(text);
        b.getStyleClass().add(styleClass);
        return b;
    }

    public static Button primaryButton(String text) {
        return button(text, "primary-button");
    }

    public static Button secondaryButton(String text) {
        return button(text, "secondary-button");
    }

    public static Button dangerButton(String text) {
        return button(text, "danger-button");
    }

    // ------------------------------------------------------------------ table columns

    public static <T> TableColumn<T, String> textCol(String title, Function<T, String> fn, double width) {
        TableColumn<T, String> col = new TableColumn<>(title);
        col.setCellValueFactory(cd -> {
            String v = cd.getValue() == null ? "" : fn.apply(cd.getValue());
            return new ReadOnlyStringWrapper(v == null ? "" : v);
        });
        if (width > 0) col.setPrefWidth(width);
        return col;
    }

    public static <T> TableColumn<T, String> numCol(String title, Function<T, Number> fn, double width) {
        TableColumn<T, String> col = new TableColumn<>(title);
        col.setCellValueFactory(cd -> {
            Number n = cd.getValue() == null ? null : fn.apply(cd.getValue());
            return new ReadOnlyStringWrapper(n == null ? "" : Nums.fmt(n.doubleValue()));
        });
        col.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setAlignment(Pos.CENTER_RIGHT);
            }
        });
        if (width > 0) col.setPrefWidth(width);
        return col;
    }

    public static <T> TableColumn<T, String> centerCol(String title, Function<T, String> fn, double width) {
        TableColumn<T, String> col = textCol(title, fn, width);
        col.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setAlignment(Pos.CENTER);
            }
        });
        return col;
    }

    public static <T> TableView<T> styledTable() {
        TableView<T> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Nothing to show"));
        table.setMinWidth(0);
        return table;
    }

    /** A filter/control row that wraps onto multiple lines on narrow windows. */
    public static FlowPane flowBar(double hgap, double vgap, Node... nodes) {
        FlowPane pane = new FlowPane(hgap, vgap, nodes);
        pane.setAlignment(Pos.BOTTOM_LEFT);
        return pane;
    }

    // ------------------------------------------------------------------ dialogs

    private static void style(Alert a) {
        a.setTitle("HisabX");
        a.setHeaderText(null);
        a.getDialogPane().setMinWidth(420);
        a.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        try {
            String css = stylesheet();
            if (css != null) a.getDialogPane().getStylesheets().add(css);
        } catch (Exception ignored) {
        }
    }

    public static void error(String message) {
        Alert a = new Alert(Alert.AlertType.ERROR);
        a.getButtonTypes().setAll(ButtonType.OK);
        a.setContentText(message);
        style(a);
        a.showAndWait();
    }

    public static void info(String message) {
        Alert a = new Alert(Alert.AlertType.INFORMATION);
        a.getButtonTypes().setAll(ButtonType.OK);
        a.setContentText(message);
        style(a);
        a.showAndWait();
    }

    public static boolean confirm(String message) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION);
        style(a);
        a.setContentText(message);
        ButtonType ok = new ButtonType("Yes", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        a.getButtonTypes().setAll(ok, cancel);
        Optional<ButtonType> res = a.showAndWait();
        return res.isPresent() && res.get() == ok;
    }

    // ------------------------------------------------------------------ CSV export

    public static void exportCsv(Window owner, String defaultFileName, List<String> headers, List<List<String>> rows) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Export to CSV");
        fc.setInitialFileName(defaultFileName);
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV files (*.csv)", "*.csv"));
        File file = fc.showSaveDialog(owner);
        if (file == null) return;
        try (BufferedWriter w = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            w.write('\uFEFF'); // BOM so Excel opens UTF-8 correctly
            w.write(csvLine(headers));
            w.newLine();
            for (List<String> row : rows) {
                w.write(csvLine(row));
                w.newLine();
            }
            info("Exported to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            error("Could not export the file:\n" + e.getMessage());
        }
    }

    private static String csvLine(List<String> cells) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) sb.append(',');
            String c = cells.get(i) == null ? "" : cells.get(i);
            if (c.contains(",") || c.contains("\"") || c.contains("\n")) {
                sb.append('"').append(c.replace("\"", "\"\"")).append('"');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Selects all text when a text field gains focus, so typing replaces the old value. */
    public static void selectAllOnFocus(TextInputControl tf) {
        tf.focusedProperty().addListener((obs, was, is) -> {
            if (is) tf.selectAll();
        });
    }

    /** Empty, styled ComboBox helper for non-editable selection lists. */
    public static <T> ComboBox<T> comboOf(double width, List<T> items) {
        ComboBox<T> cb = combo(width);
        cb.setItems(FXCollections.observableArrayList(items));
        return cb;
    }

    public static Insets pad(double top, double right, double bottom, double left) {
        return new Insets(top, right, bottom, left);
    }
}
