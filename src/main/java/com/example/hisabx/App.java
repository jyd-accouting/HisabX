package com.example.hisabx;

import com.example.hisabx.db.Database;
import com.example.hisabx.ui.MainShell;
import com.example.hisabx.ui.Ui;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;

import java.nio.file.Path;

/**
 * HisabX - simple desktop accounting & bookkeeping.
 * Entry point: opens the embedded SQLite database (or creates it on first run) and shows the main window.
 */
public class App extends Application {

    @Override
    public void start(Stage stage) {
        try {
            String dbPath = System.getProperty("hisabx.db");
            if (dbPath == null || dbPath.isBlank()) {
                dbPath = Path.of(System.getProperty("user.home"), ".hisabx", "hisabx.db").toString();
            }
            Database.init(dbPath);
            Ctx.reload();
        } catch (Exception e) {
            Alert a = new Alert(Alert.AlertType.ERROR,
                    "Could not open the HisabX database:\n" + e.getMessage());
            a.setTitle("HisabX");
            a.setHeaderText("Startup error");
            a.showAndWait();
            Platform.exit();
            return;
        }

        MainShell shell = new MainShell(stage);
        double screenW = Ui.logicalScreenWidth();
        double screenH = Ui.logicalScreenHeight();
        double w = Math.min(1360, screenW - 20);
        // Leave room for the window title bar / taskbar so nothing spills off-screen.
        double h = Math.min(850, screenH - 64);
        Scene scene = new Scene(shell, w, h);
        var css = App.class.getResource("styles.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());

        stage.setTitle("HisabX \u2014 " + Ctx.companyName());
        stage.setMinWidth(Math.min(1080, w));
        stage.setMinHeight(Math.min(620, h));
        stage.setScene(scene);
        stage.setX((screenW - w) / 2);
        stage.setY((screenH - h) / 2);
        stage.show();
    }

    @Override
    public void stop() {
        Database.close();
    }
}
