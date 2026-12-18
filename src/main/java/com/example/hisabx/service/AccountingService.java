package com.example.hisabx.service;

import com.example.hisabx.db.Database;
import com.example.hisabx.model.Account;
import com.example.hisabx.model.Party;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherLine;
import com.example.hisabx.model.VoucherType;
import com.example.hisabx.util.Nums;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Core bookkeeping operations: settings, chart of accounts, parties and vouchers.
 */
public class AccountingService {

    public static final double EPS = 0.005;

    // ------------------------------------------------------------------ settings

    public String setting(String key, String def) {
        try (PreparedStatement ps = Database.get().prepareStatement("SELECT value FROM settings WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : def;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public void setSetting(String key, String value) {
        try (PreparedStatement ps = Database.get().prepareStatement(
                "INSERT INTO settings(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value")) {
            ps.setString(1, key);
            ps.setString(2, value == null ? "" : value);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public long defaultAccountId(String role) {
        String v = setting("default." + role + ".account_id", "");
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public Account defaultAccount(String role) {
        long id = defaultAccountId(role);
        return id > 0 ? account(id) : null;
    }

    // ------------------------------------------------------------------ accounts

    private static Account mapAccount(ResultSet rs) throws SQLException {
        return new Account(rs.getLong("id"), rs.getString("code"), rs.getString("name"), rs.getString("type"),
                rs.getString("group_name"), rs.getInt("is_cash") != 0, rs.getInt("is_system") != 0,
                rs.getInt("is_active") != 0);
    }

    public List<Account> accounts(boolean includeInactive) {
        List<Account> list = new ArrayList<>();
        String sql = "SELECT * FROM accounts " + (includeInactive ? "" : "WHERE is_active = 1 ") + "ORDER BY code";
        try (Statement st = Database.get().createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) list.add(mapAccount(rs));
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return list;
    }

    public Account account(long id) {
        try (PreparedStatement ps = Database.get().prepareStatement("SELECT * FROM accounts WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapAccount(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public long saveAccount(Account a) {
        String code = a.code() == null ? "" : a.code().trim();
        String name = a.name() == null ? "" : a.name().trim();
        String group = a.group() == null ? "" : a.group().trim();
        if (code.isEmpty()) throw new IllegalArgumentException("Account code is required.");
        if (name.isEmpty()) throw new IllegalArgumentException("Account name is required.");
        if (!isValidType(a.type())) throw new IllegalArgumentException("Select a valid account type.");
        if (group.isEmpty()) group = "Other " + new Account(0, "", "", a.type(), "", false, false, true).typeLabel() + "s";
        final String fGroup = group;

        try (PreparedStatement dup = Database.get().prepareStatement(
                "SELECT id FROM accounts WHERE code = ? COLLATE NOCASE AND id <> ?")) {
            dup.setString(1, code);
            dup.setLong(2, a.id());
            try (ResultSet rs = dup.executeQuery()) {
                if (rs.next()) throw new IllegalArgumentException("Account code '" + code + "' already exists.");
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }

        return tx(c -> {
            if (a.id() == 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO accounts(code, name, type, group_name, is_cash, is_system, is_active) VALUES(?,?,?,?,?,0,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, code);
                    ps.setString(2, name);
                    ps.setString(3, a.type());
                    ps.setString(4, fGroup);
                    ps.setInt(5, a.cash() ? 1 : 0);
                    ps.setInt(6, a.active() ? 1 : 0);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        return keys.getLong(1);
                    }
                }
            } else {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE accounts SET code=?, name=?, type=?, group_name=?, is_cash=?, is_active=? WHERE id=?")) {
                    ps.setString(1, code);
                    ps.setString(2, name);
                    ps.setString(3, a.type());
                    ps.setString(4, fGroup);
                    ps.setInt(5, a.cash() ? 1 : 0);
                    ps.setInt(6, a.active() ? 1 : 0);
                    ps.setLong(7, a.id());
                    ps.executeUpdate();
                }
                return a.id();
            }
        });
    }

    private static boolean isValidType(String t) {
        return Account.ASSET.equals(t) || Account.LIABILITY.equals(t) || Account.EQUITY.equals(t)
                || Account.INCOME.equals(t) || Account.EXPENSE.equals(t);
    }

    public void deleteAccount(long id) {
        Account a = account(id);
        if (a == null) return;
        if (a.system()) throw new IllegalArgumentException("System accounts cannot be deleted.");
        try {
            if (count("SELECT COUNT(*) FROM voucher_lines WHERE account_id = ?", id) > 0) {
                throw new IllegalArgumentException("This account has voucher entries, so it cannot be deleted. "
                        + "You can mark it inactive instead.");
            }
            if (count("SELECT COUNT(*) FROM fixed_assets WHERE account_id = ? OR accum_account_id = ? OR expense_account_id = ?",
                    id, id, id) > 0) {
                throw new IllegalArgumentException("This account is used by a fixed asset and cannot be deleted.");
            }
            if (count("SELECT COUNT(*) FROM settings WHERE key LIKE 'default.%' AND value = ?", String.valueOf(id)) > 0) {
                throw new IllegalArgumentException("This account is set as a default account in Settings. "
                        + "Change the default first.");
            }
            try (PreparedStatement ps = Database.get().prepareStatement("DELETE FROM accounts WHERE id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private long count(String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public boolean isReceivableAccount(long accountId) {
        return accountId > 0 && accountId == defaultAccountId("ar");
    }

    public boolean isPayableAccount(long accountId) {
        return accountId > 0 && accountId == defaultAccountId("ap");
    }

    // ------------------------------------------------------------------ parties

    private static Party mapParty(ResultSet rs) throws SQLException {
        return new Party(rs.getLong("id"), rs.getString("name"), rs.getString("party_type"),
                nvl(rs.getString("phone")), nvl(rs.getString("email")), nvl(rs.getString("address")),
                rs.getInt("is_active") != 0);
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    public List<Party> parties(boolean includeInactive) {
        List<Party> list = new ArrayList<>();
        String sql = "SELECT * FROM parties " + (includeInactive ? "" : "WHERE is_active = 1 ") + "ORDER BY name COLLATE NOCASE";
        try (Statement st = Database.get().createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) list.add(mapParty(rs));
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return list;
    }

    public Party party(long id) {
        try (PreparedStatement ps = Database.get().prepareStatement("SELECT * FROM parties WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapParty(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public long saveParty(Party p) {
        String name = p.name() == null ? "" : p.name().trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Party name is required.");
        String type = isValidPartyType(p.type()) ? p.type() : Party.BOTH;
        try (PreparedStatement dup = Database.get().prepareStatement(
                "SELECT id FROM parties WHERE name = ? COLLATE NOCASE AND id <> ?")) {
            dup.setString(1, name);
            dup.setLong(2, p.id());
            try (ResultSet rs = dup.executeQuery()) {
                if (rs.next()) throw new IllegalArgumentException("A party named '" + name + "' already exists.");
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return tx(c -> {
            if (p.id() == 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO parties(name, party_type, phone, email, address, is_active) VALUES(?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, name);
                    ps.setString(2, type);
                    ps.setString(3, p.phone());
                    ps.setString(4, p.email());
                    ps.setString(5, p.address());
                    ps.setInt(6, p.active() ? 1 : 0);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        return keys.getLong(1);
                    }
                }
            } else {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE parties SET name=?, party_type=?, phone=?, email=?, address=?, is_active=? WHERE id=?")) {
                    ps.setString(1, name);
                    ps.setString(2, type);
                    ps.setString(3, p.phone());
                    ps.setString(4, p.email());
                    ps.setString(5, p.address());
                    ps.setInt(6, p.active() ? 1 : 0);
                    ps.setLong(7, p.id());
                    ps.executeUpdate();
                }
                return p.id();
            }
        });
    }

    private static boolean isValidPartyType(String t) {
        return Party.CUSTOMER.equals(t) || Party.SUPPLIER.equals(t) || Party.BOTH.equals(t);
    }

    public long findOrCreateParty(String name, String defaultType) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) return -1;
        try (PreparedStatement ps = Database.get().prepareStatement("SELECT id FROM parties WHERE name = ? COLLATE NOCASE")) {
            ps.setString(1, n);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        String type = isValidPartyType(defaultType) ? defaultType : Party.BOTH;
        long id = saveParty(new Party(0, n, type, "", "", "", true));
        return id;
    }

    public void deleteParty(long id) {
        try {
            if (count("SELECT COUNT(*) FROM voucher_lines WHERE party_id = ?", id) > 0) {
                throw new IllegalArgumentException("This party has voucher transactions and cannot be deleted.");
            }
            try (PreparedStatement ps = Database.get().prepareStatement("DELETE FROM parties WHERE id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Map of partyId -> [receivable, payable] as of a date (only parties with a non-zero balance are included). */
    public Map<Long, double[]> partyBalances(LocalDate asOf) {
        long arId = defaultAccountId("ar");
        long apId = defaultAccountId("ap");
        Map<Long, double[]> map = new HashMap<>();
        String sql = """
                SELECT l.party_id, l.account_id,
                       COALESCE(SUM(l.debit), 0) AS dr, COALESCE(SUM(l.credit), 0) AS cr
                FROM voucher_lines l
                JOIN vouchers v ON v.id = l.voucher_id
                WHERE l.party_id IS NOT NULL AND v.voucher_date <= ?
                GROUP BY l.party_id, l.account_id
                """;
        try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            ps.setString(1, asOf.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long partyId = rs.getLong(1);
                    long accId = rs.getLong(2);
                    double net = rs.getDouble(3) - rs.getDouble(4);
                    if (accId == arId) {
                        double[] b = map.computeIfAbsent(partyId, k -> new double[2]);
                        b[0] += net;
                    } else if (accId == apId) {
                        double[] b = map.computeIfAbsent(partyId, k -> new double[2]);
                        b[1] += -net;
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return map;
    }

    // ------------------------------------------------------------------ vouchers

    private List<VoucherLine> loadLines(Connection c, long voucherId) throws SQLException {
        List<VoucherLine> lines = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM voucher_lines WHERE voucher_id = ? ORDER BY line_no, id")) {
            ps.setLong(1, voucherId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long pid = rs.getLong("party_id");
                    Long partyId = rs.wasNull() ? null : pid;
                    String due = rs.getString("due_date");
                    lines.add(new VoucherLine(rs.getLong("id"), rs.getInt("line_no"), rs.getLong("account_id"),
                            partyId, due == null || due.isBlank() ? null : LocalDate.parse(due),
                            rs.getString("description"), Nums.round2(rs.getDouble("debit")),
                            Nums.round2(rs.getDouble("credit"))));
                }
            }
        }
        return lines;
    }

    private Voucher mapVoucher(Connection c, ResultSet rs) throws SQLException {
        long id = rs.getLong("id");
        return new Voucher(id, rs.getString("voucher_no"), rs.getString("voucher_type"),
                LocalDate.parse(rs.getString("voucher_date")), nvl(rs.getString("reference")),
                nvl(rs.getString("narration")), loadLines(c, id));
    }

    /**
     * Lists vouchers newest first, optionally filtered by type, date range and a free-text search
     * (matches voucher no, reference, narration or a party name on the voucher).
     */
    public List<Voucher> vouchers(String type, LocalDate from, LocalDate to, String search) {
        StringBuilder sql = new StringBuilder("SELECT * FROM vouchers WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (type != null && !type.isBlank()) {
            sql.append(" AND voucher_type = ?");
            params.add(type);
        }
        if (from != null) {
            sql.append(" AND voucher_date >= ?");
            params.add(from.toString());
        }
        if (to != null) {
            sql.append(" AND voucher_date <= ?");
            params.add(to.toString());
        }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim() + "%";
            sql.append(" AND (voucher_no LIKE ? OR IFNULL(reference,'') LIKE ? OR IFNULL(narration,'') LIKE ? "
                    + "OR id IN (SELECT l.voucher_id FROM voucher_lines l JOIN parties p ON p.id = l.party_id "
                    + "WHERE p.name LIKE ?))");
            params.add(like);
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY voucher_date DESC, id DESC");

        List<Voucher> list = new ArrayList<>();
        Connection c = Database.get();
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapVoucher(c, rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return list;
    }

    /** The most recent vouchers by date (used by the dashboard). */
    public List<Voucher> recentVouchers(int limit) {
        Connection c = Database.get();
        List<Voucher> list = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM vouchers ORDER BY voucher_date DESC, id DESC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapVoucher(c, rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return list;
    }

    public Voucher voucher(long id) {
        Connection c = Database.get();
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM vouchers WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapVoucher(c, rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public String nextVoucherNo(String typeCode) {
        try {
            return nextVoucherNo(Database.get(), typeCode);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private String nextVoucherNo(Connection c, String typeCode) throws SQLException {
        VoucherType t = VoucherType.of(typeCode);
        String prefix = t.prefix + "-";
        int max = 0;
        try (PreparedStatement ps = c.prepareStatement("SELECT voucher_no FROM vouchers WHERE voucher_no LIKE ?")) {
            ps.setString(1, prefix + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String no = rs.getString(1);
                    String tail = no.substring(prefix.length());
                    try {
                        max = Math.max(max, Integer.parseInt(tail));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return String.format("%s%04d", prefix, max + 1);
    }

    /** Validates a voucher and returns a list of human-readable problems (empty when valid). */
    public List<String> validate(Voucher v) {
        List<String> errors = new ArrayList<>();
        if (v.date() == null) errors.add("Voucher date is required.");
        if (v.type() == null || !isValidVoucherType(v.type())) errors.add("Select a valid voucher type.");
        if (v.lines() == null || v.lines().size() < 2) {
            errors.add("A voucher needs at least two lines.");
            return errors;
        }
        long arId = defaultAccountId("ar");
        long apId = defaultAccountId("ap");
        Map<Long, Account> cache = new HashMap<>();
        double dr = 0, cr = 0;
        for (int i = 0; i < v.lines().size(); i++) {
            VoucherLine l = v.lines().get(i);
            String tag = "Line " + (i + 1) + ": ";
            Account acc = cache.computeIfAbsent(l.accountId(), id -> id > 0 ? account(id) : null);
            if (acc == null) {
                errors.add(tag + "select an account.");
                continue;
            }
            double d = Nums.round2(l.debit());
            double c2 = Nums.round2(l.credit());
            if (d < 0 || c2 < 0) errors.add(tag + "amount cannot be negative.");
            if (d > 0 && c2 > 0) errors.add(tag + "enter either a debit or a credit, not both.");
            if (d == 0 && c2 == 0) errors.add(tag + "enter a debit or credit amount.");
            if ((acc.id() == arId || acc.id() == apId) && l.partyId() == null) {
                errors.add(tag + "select or type a party for " + acc.name() + ".");
            }
            dr += d;
            cr += c2;
        }
        dr = Nums.round2(dr);
        cr = Nums.round2(cr);
        if (Math.abs(dr - cr) >= EPS) {
            errors.add("Voucher is not balanced. Total debit " + Nums.fmt(dr) + " vs total credit " + Nums.fmt(cr)
                    + " (difference " + Nums.fmt(Math.abs(dr - cr)) + ").");
        }
        return errors;
    }

    private static boolean isValidVoucherType(String t) {
        for (VoucherType vt : VoucherType.values()) if (vt.code.equals(t)) return true;
        return false;
    }

    /** Inserts or updates a voucher with its lines. Returns the voucher id. */
    public long saveVoucher(Voucher v) {
        List<String> errors = validate(v);
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("\n", errors));

        try {
            return tx(c -> {
                String no = v.no();
                long id = v.id();
                if (id == 0) {
                    if (no == null || no.isBlank()) no = nextVoucherNo(c, v.type());
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO vouchers(voucher_no, voucher_type, voucher_date, reference, narration) VALUES(?,?,?,?,?)",
                            Statement.RETURN_GENERATED_KEYS)) {
                        ps.setString(1, no);
                        ps.setString(2, v.type());
                        ps.setString(3, v.date().toString());
                        ps.setString(4, v.reference() == null ? "" : v.reference());
                        ps.setString(5, v.narration() == null ? "" : v.narration());
                        ps.executeUpdate();
                        try (ResultSet keys = ps.getGeneratedKeys()) {
                            keys.next();
                            id = keys.getLong(1);
                        }
                    }
                } else {
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE vouchers SET voucher_no=?, voucher_type=?, voucher_date=?, reference=?, narration=? WHERE id=?")) {
                        ps.setString(1, no == null ? "" : no);
                        ps.setString(2, v.type());
                        ps.setString(3, v.date().toString());
                        ps.setString(4, v.reference() == null ? "" : v.reference());
                        ps.setString(5, v.narration() == null ? "" : v.narration());
                        ps.setLong(6, id);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM voucher_lines WHERE voucher_id = ?")) {
                        ps.setLong(1, id);
                        ps.executeUpdate();
                    }
                }

                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO voucher_lines(voucher_id, line_no, account_id, party_id, due_date, description, debit, credit) "
                                + "VALUES(?,?,?,?,?,?,?,?)")) {
                    int n = 0;
                    for (VoucherLine l : v.lines()) {
                        n++;
                        ps.setLong(1, id);
                        ps.setInt(2, n);
                        ps.setLong(3, l.accountId());
                        if (l.partyId() == null) ps.setNull(4, Types.INTEGER);
                        else ps.setLong(4, l.partyId());
                        if (l.dueDate() == null) ps.setNull(5, Types.VARCHAR);
                        else ps.setString(5, l.dueDate().toString());
                        ps.setString(6, l.description() == null ? "" : l.description());
                        ps.setDouble(7, Nums.round2(l.debit()));
                        ps.setDouble(8, Nums.round2(l.credit()));
                        ps.executeUpdate();
                    }
                }
                return id;
            });
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            String m = e.getCause() != null ? String.valueOf(e.getCause().getMessage()) : String.valueOf(e.getMessage());
            if (m.contains("UNIQUE") && m.contains("voucher_no")) {
                throw new IllegalArgumentException("Voucher number '" + v.no() + "' already exists.");
            }
            throw e;
        }
    }

    public void deleteVoucher(long id) {
        tx(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE depreciation_entries SET voucher_id = NULL WHERE voucher_id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM voucher_lines WHERE voucher_id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM vouchers WHERE id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
            return null;
        });
    }

    // ------------------------------------------------------------------ balances

    /** Signed balance (debit - credit) of an account as of a date. */
    public double accountSignedBalance(long accountId, LocalDate asOf) {
        String sql = """
                SELECT COALESCE(SUM(l.debit - l.credit), 0)
                FROM voucher_lines l JOIN vouchers v ON v.id = l.voucher_id
                WHERE l.account_id = ? AND v.voucher_date <= ?
                """;
        try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            ps.setLong(1, accountId);
            ps.setString(2, asOf.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return Nums.round2(rs.next() ? rs.getDouble(1) : 0);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Balance on the account's normal side (positive for a normal balance). */
    public double accountNaturalBalance(Account a, LocalDate asOf) {
        double signed = accountSignedBalance(a.id(), asOf);
        return a.debitNormal() ? signed : -signed;
    }

    public double cashAndBankTotal(LocalDate asOf) {
        String sql = """
                SELECT COALESCE(SUM(l.debit - l.credit), 0)
                FROM voucher_lines l
                JOIN vouchers v ON v.id = l.voucher_id
                JOIN accounts a ON a.id = l.account_id
                WHERE a.is_cash = 1 AND v.voucher_date <= ?
                """;
        try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            ps.setString(1, asOf.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return Nums.round2(rs.next() ? rs.getDouble(1) : 0);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ tx helper

    @FunctionalInterface
    public interface SqlWork<T> {
        T run(Connection c) throws SQLException;
    }

    private static final ThreadLocal<Integer> TX_DEPTH = ThreadLocal.withInitial(() -> 0);

    /**
     * Runs work inside a database transaction. Nested calls join the outer transaction,
     * so different services can compose atomic operations.
     */
    public <T> T tx(SqlWork<T> work) {
        Connection c = Database.get();
        int depth = TX_DEPTH.get();
        try {
            if (depth == 0) c.setAutoCommit(false);
            TX_DEPTH.set(depth + 1);
            try {
                T result = work.run(c);
                if (depth == 0) c.commit();
                return result;
            } catch (Exception e) {
                if (depth == 0) {
                    try {
                        c.rollback();
                    } catch (SQLException ignored) {
                    }
                }
                if (e instanceof RuntimeException re) throw re;
                throw new IllegalStateException(e.getMessage(), e);
            } finally {
                TX_DEPTH.set(depth);
                if (depth == 0) {
                    try {
                        c.setAutoCommit(true);
                    } catch (SQLException ignored) {
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Helper used by other services to list all vouchers in a period with their lines loaded. */
    public List<Voucher> vouchersInPeriod(LocalDate from, LocalDate to) {
        return vouchers(null, from, to, null);
    }

    /** All account balances (debit and credit totals) as of a date, keyed by account id. */
    public Map<Long, double[]> totalsAsOf(LocalDate asOf) {
        Map<Long, double[]> totals = new LinkedHashMap<>();
        String sql = """
                SELECT l.account_id, COALESCE(SUM(l.debit), 0) AS dr, COALESCE(SUM(l.credit), 0) AS cr
                FROM voucher_lines l JOIN vouchers v ON v.id = l.voucher_id
                WHERE v.voucher_date <= ?
                GROUP BY l.account_id
                """;
        try (PreparedStatement ps = Database.get().prepareStatement(sql)) {
            ps.setString(1, asOf.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    totals.put(rs.getLong(1), new double[]{rs.getDouble(2), rs.getDouble(3)});
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return totals;
    }
}
