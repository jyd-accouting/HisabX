package com.example.hisabx.db;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single embedded SQLite database for HisabX.
 * The database file lives in the user's home directory (~/.hisabx/hisabx.db) unless
 * overridden with the "hisabx.db" system property.
 */
public final class Database {

    private static Connection conn;
    private static String dbPath = "";

    private Database() {
    }

    public static synchronized void init(String path) {
        close();
        try {
            boolean memory = ":memory:".equals(path);
            if (!memory) {
                Path p = Path.of(path).toAbsolutePath();
                if (p.getParent() != null) Files.createDirectories(p.getParent());
                dbPath = p.toString();
            } else {
                dbPath = path;
            }
            String url = memory ? "jdbc:sqlite::memory:" : "jdbc:sqlite:" + dbPath;
            conn = DriverManager.getConnection(url);
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
            }
            createSchema();
            seed();
        } catch (Exception e) {
            throw new IllegalStateException("Unable to open database: " + e.getMessage(), e);
        }
    }

    public static Connection get() {
        if (conn == null) throw new IllegalStateException("Database has not been initialised");
        return conn;
    }

    public static String path() {
        return dbPath;
    }

    public static synchronized void close() {
        if (conn != null) {
            try {
                conn.close();
            } catch (SQLException ignored) {
            }
            conn = null;
        }
    }

    /** Writes a consistent copy of the database to the given destination file using VACUUM INTO. */
    public static void backup(String destFile) {
        try (PreparedStatement ps = get().prepareStatement("VACUUM INTO ?")) {
            ps.setString(1, destFile);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Backup failed: " + e.getMessage(), e);
        }
    }

    private static void createSchema() throws SQLException {
        String[] ddl = {
                """
                CREATE TABLE IF NOT EXISTS settings (
                    key   TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS accounts (
                    id         INTEGER PRIMARY KEY AUTOINCREMENT,
                    code       TEXT NOT NULL UNIQUE,
                    name       TEXT NOT NULL,
                    type       TEXT NOT NULL,
                    group_name TEXT NOT NULL,
                    is_cash    INTEGER NOT NULL DEFAULT 0,
                    is_system  INTEGER NOT NULL DEFAULT 0,
                    is_active  INTEGER NOT NULL DEFAULT 1
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS parties (
                    id        INTEGER PRIMARY KEY AUTOINCREMENT,
                    name      TEXT NOT NULL UNIQUE COLLATE NOCASE,
                    party_type TEXT NOT NULL DEFAULT 'BOTH',
                    phone     TEXT,
                    email     TEXT,
                    address   TEXT,
                    is_active INTEGER NOT NULL DEFAULT 1
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS vouchers (
                    id           INTEGER PRIMARY KEY AUTOINCREMENT,
                    voucher_no   TEXT NOT NULL UNIQUE,
                    voucher_type TEXT NOT NULL,
                    voucher_date TEXT NOT NULL,
                    reference    TEXT,
                    narration    TEXT,
                    created_at   TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS voucher_lines (
                    id          INTEGER PRIMARY KEY AUTOINCREMENT,
                    voucher_id  INTEGER NOT NULL REFERENCES vouchers(id) ON DELETE CASCADE,
                    line_no     INTEGER NOT NULL,
                    account_id  INTEGER NOT NULL REFERENCES accounts(id),
                    party_id    INTEGER REFERENCES parties(id),
                    due_date    TEXT,
                    description TEXT,
                    debit       REAL NOT NULL DEFAULT 0,
                    credit      REAL NOT NULL DEFAULT 0
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS fixed_assets (
                    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
                    code                TEXT NOT NULL UNIQUE COLLATE NOCASE,
                    name                TEXT NOT NULL,
                    category            TEXT,
                    account_id          INTEGER NOT NULL REFERENCES accounts(id),
                    accum_account_id    INTEGER NOT NULL REFERENCES accounts(id),
                    expense_account_id  INTEGER NOT NULL REFERENCES accounts(id),
                    acquisition_date    TEXT NOT NULL,
                    cost                REAL NOT NULL,
                    salvage             REAL NOT NULL DEFAULT 0,
                    useful_life_years   REAL NOT NULL DEFAULT 0,
                    rate_percent        REAL NOT NULL DEFAULT 0,
                    method              TEXT NOT NULL DEFAULT 'STRAIGHT_LINE',
                    status              TEXT NOT NULL DEFAULT 'ACTIVE',
                    disposal_date       TEXT,
                    disposal_proceeds   REAL NOT NULL DEFAULT 0,
                    notes               TEXT
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS depreciation_entries (
                    id           INTEGER PRIMARY KEY AUTOINCREMENT,
                    asset_id     INTEGER NOT NULL REFERENCES fixed_assets(id) ON DELETE CASCADE,
                    voucher_id   INTEGER REFERENCES vouchers(id) ON DELETE SET NULL,
                    posting_date TEXT NOT NULL,
                    amount       REAL NOT NULL
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_lines_voucher ON voucher_lines(voucher_id)",
                "CREATE INDEX IF NOT EXISTS idx_lines_account ON voucher_lines(account_id)",
                "CREATE INDEX IF NOT EXISTS idx_lines_party ON voucher_lines(party_id)",
                "CREATE INDEX IF NOT EXISTS idx_vouchers_date ON vouchers(voucher_date)",
                "CREATE INDEX IF NOT EXISTS idx_dep_asset ON depreciation_entries(asset_id)"
        };
        try (Statement st = conn.createStatement()) {
            for (String sql : ddl) st.execute(sql);
        }
    }

    private record SeedAccount(String code, String name, String type, String group, boolean cash, boolean system) {
        SeedAccount(String code, String name, String type, String group) {
            this(code, name, type, group, false, false);
        }
    }

    private static void seed() throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM accounts")) {
            if (rs.next() && rs.getInt(1) > 0) return;
        }

        SeedAccount[] accounts = {
                // Assets
                new SeedAccount("1000", "Cash in Hand", "ASSET", "Cash & Cash Equivalents", true, true),
                new SeedAccount("1010", "Bank Account", "ASSET", "Cash & Cash Equivalents", true, true),
                new SeedAccount("1100", "Accounts Receivable", "ASSET", "Current Assets", false, true),
                new SeedAccount("1200", "Inventory", "ASSET", "Current Assets"),
                new SeedAccount("1300", "Advances & Deposits", "ASSET", "Current Assets"),
                new SeedAccount("1500", "Furniture & Fixtures", "ASSET", "Fixed Assets"),
                new SeedAccount("1510", "Office Equipment", "ASSET", "Fixed Assets"),
                new SeedAccount("1520", "Machinery & Equipment", "ASSET", "Fixed Assets"),
                new SeedAccount("1530", "Vehicles", "ASSET", "Fixed Assets"),
                new SeedAccount("1540", "Computer & IT Equipment", "ASSET", "Fixed Assets"),
                new SeedAccount("1550", "Building", "ASSET", "Fixed Assets"),
                new SeedAccount("1590", "Accumulated Depreciation", "ASSET", "Fixed Assets"),
                // Liabilities
                new SeedAccount("2000", "Accounts Payable", "LIABILITY", "Current Liabilities", false, true),
                new SeedAccount("2100", "Accrued Expenses", "LIABILITY", "Current Liabilities"),
                new SeedAccount("2200", "VAT / Sales Tax Payable", "LIABILITY", "Current Liabilities"),
                new SeedAccount("2300", "Salaries Payable", "LIABILITY", "Current Liabilities"),
                new SeedAccount("2500", "Long-term Loan", "LIABILITY", "Long-term Liabilities"),
                // Equity
                new SeedAccount("3000", "Owner's Capital", "EQUITY", "Equity", false, true),
                new SeedAccount("3100", "Owner's Drawings", "EQUITY", "Equity"),
                new SeedAccount("3200", "Retained Earnings", "EQUITY", "Equity"),
                // Income
                new SeedAccount("4000", "Sales Revenue", "INCOME", "Operating Income"),
                new SeedAccount("4100", "Service Income", "INCOME", "Operating Income"),
                new SeedAccount("4200", "Other Income", "INCOME", "Other Income"),
                new SeedAccount("4300", "Gain on Disposal of Assets", "INCOME", "Other Income"),
                // Expenses
                new SeedAccount("5000", "Purchases", "EXPENSE", "Cost of Sales"),
                new SeedAccount("5100", "Cost of Goods Sold", "EXPENSE", "Cost of Sales"),
                new SeedAccount("6000", "Salaries & Wages", "EXPENSE", "Operating Expenses"),
                new SeedAccount("6010", "Rent Expense", "EXPENSE", "Operating Expenses"),
                new SeedAccount("6020", "Utilities Expense", "EXPENSE", "Operating Expenses"),
                new SeedAccount("6030", "Office Supplies", "EXPENSE", "Operating Expenses"),
                new SeedAccount("6040", "Travel & Conveyance", "EXPENSE", "Operating Expenses"),
                new SeedAccount("6050", "Marketing & Advertising", "EXPENSE", "Operating Expenses"),
                new SeedAccount("6060", "Depreciation Expense", "EXPENSE", "Operating Expenses"),
                new SeedAccount("6070", "Loss on Disposal of Assets", "EXPENSE", "Other Expenses"),
                new SeedAccount("6080", "Bank Charges", "EXPENSE", "Operating Expenses"),
                new SeedAccount("6090", "Miscellaneous Expense", "EXPENSE", "Operating Expenses")
        };

        Map<String, Long> idsByCode = new LinkedHashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO accounts(code, name, type, group_name, is_cash, is_system, is_active) VALUES(?,?,?,?,?,?,1)",
                Statement.RETURN_GENERATED_KEYS)) {
            for (SeedAccount a : accounts) {
                ps.setString(1, a.code());
                ps.setString(2, a.name());
                ps.setString(3, a.type());
                ps.setString(4, a.group());
                ps.setInt(5, a.cash() ? 1 : 0);
                ps.setInt(6, a.system() ? 1 : 0);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) idsByCode.put(a.code(), keys.getLong(1));
                }
            }
        }

        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("company.name", "My Company");
        defaults.put("currency.symbol", "\u09F3");
        defaults.put("fy.start.month", "1");
        putDefaultAccount(defaults, idsByCode, "cash", "1000");
        putDefaultAccount(defaults, idsByCode, "bank", "1010");
        putDefaultAccount(defaults, idsByCode, "ar", "1100");
        putDefaultAccount(defaults, idsByCode, "ap", "2000");
        putDefaultAccount(defaults, idsByCode, "sales", "4000");
        putDefaultAccount(defaults, idsByCode, "purchases", "5000");
        putDefaultAccount(defaults, idsByCode, "depr_expense", "6060");
        putDefaultAccount(defaults, idsByCode, "accum_depr", "1590");
        putDefaultAccount(defaults, idsByCode, "gain_disposal", "4300");
        putDefaultAccount(defaults, idsByCode, "loss_disposal", "6070");
        putDefaultAccount(defaults, idsByCode, "retained_earnings", "3200");

        try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO settings(key, value) VALUES(?, ?)")) {
            for (Map.Entry<String, String> e : defaults.entrySet()) {
                ps.setString(1, e.getKey());
                ps.setString(2, e.getValue());
                ps.executeUpdate();
            }
        }
    }

    private static void putDefaultAccount(Map<String, String> defaults, Map<String, Long> idsByCode,
                                          String role, String code) {
        Long id = idsByCode.get(code);
        if (id != null) defaults.put("default." + role + ".account_id", String.valueOf(id));
    }
}
