package com.example.hisabx.service;

import com.example.hisabx.db.Database;
import com.example.hisabx.model.Account;
import com.example.hisabx.model.DepEntry;
import com.example.hisabx.model.FixedAsset;
import com.example.hisabx.model.Reports.AssetRegisterRow;
import com.example.hisabx.model.Voucher;
import com.example.hisabx.model.VoucherLine;
import com.example.hisabx.model.VoucherType;
import com.example.hisabx.util.Nums;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Fixed asset register, depreciation calculation / posting and asset disposal.
 *
 * Depreciation conventions:
 *  - Depreciation is charged monthly, starting in the month of acquisition (inclusive).
 *  - Straight Line: (cost - salvage) / useful life in months.
 *  - Reducing Balance: monthly rate = annual rate / 12 applied to the opening book value.
 *  - Depreciation never takes an asset below its salvage value, and stops in the month of disposal.
 */
public class AssetService {

    private static final double EPS = 0.005;
    private final AccountingService svc = new AccountingService();

    public record DepPreview(FixedAsset asset, double posted, double due, double posting) {
    }

    public record DepPostResult(int assetCount, double total, String voucherNo, long voucherId) {
    }

    public record DisposalResult(String voucherNo, double accumulatedDepreciation, double netBookValue,
                                 double gainLoss) {
    }

    // ------------------------------------------------------------------ CRUD

    private static FixedAsset map(ResultSet rs) throws SQLException {
        String dd = rs.getString("disposal_date");
        return new FixedAsset(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                rs.getString("category") == null ? "" : rs.getString("category"),
                rs.getLong("account_id"), rs.getLong("accum_account_id"), rs.getLong("expense_account_id"),
                LocalDate.parse(rs.getString("acquisition_date")), rs.getDouble("cost"), rs.getDouble("salvage"),
                rs.getDouble("useful_life_years"), rs.getDouble("rate_percent"), rs.getString("method"),
                rs.getString("status"), dd == null || dd.isBlank() ? null : LocalDate.parse(dd),
                rs.getDouble("disposal_proceeds"), rs.getString("notes") == null ? "" : rs.getString("notes"));
    }

    public List<FixedAsset> assets() {
        List<FixedAsset> list = new ArrayList<>();
        try (Statement st = Database.get().createStatement();
             ResultSet rs = st.executeQuery("SELECT * FROM fixed_assets ORDER BY code COLLATE NOCASE")) {
            while (rs.next()) list.add(map(rs));
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return list;
    }

    public FixedAsset asset(long id) {
        try (PreparedStatement ps = Database.get().prepareStatement("SELECT * FROM fixed_assets WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    public String nextAssetCode() {
        int max = 0;
        try (Statement st = Database.get().createStatement();
             ResultSet rs = st.executeQuery("SELECT code FROM fixed_assets WHERE code LIKE 'FA-%'")) {
            while (rs.next()) {
                try {
                    max = Math.max(max, Integer.parseInt(rs.getString(1).substring(3)));
                } catch (Exception ignored) {
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return String.format("FA-%04d", max + 1);
    }

    public long saveAsset(FixedAsset a) {
        String code = a.code() == null ? "" : a.code().trim();
        String name = a.name() == null ? "" : a.name().trim();
        if (code.isEmpty()) code = nextAssetCode();
        if (name.isEmpty()) throw new IllegalArgumentException("Asset name is required.");
        if (a.acquisitionDate() == null) throw new IllegalArgumentException("Acquisition date is required.");
        if (a.cost() <= 0) throw new IllegalArgumentException("Cost must be greater than zero.");
        if (a.salvage() < 0) throw new IllegalArgumentException("Salvage value cannot be negative.");
        if (a.salvage() >= a.cost()) throw new IllegalArgumentException("Salvage value must be less than the cost.");
        if (a.accountId() <= 0 || a.accumAccountId() <= 0 || a.expenseAccountId() <= 0) {
            throw new IllegalArgumentException("Select the asset, accumulated depreciation and depreciation expense accounts.");
        }
        boolean sl = !FixedAsset.REDUCING_BALANCE.equals(a.method());
        if (sl && a.usefulLifeYears() <= 0) {
            throw new IllegalArgumentException("Useful life (years) must be greater than zero for straight line depreciation.");
        }
        if (!sl && a.ratePercent() <= 0) {
            throw new IllegalArgumentException("Annual rate (%) must be greater than zero for reducing balance depreciation.");
        }
        try (PreparedStatement dup = Database.get().prepareStatement(
                "SELECT id FROM fixed_assets WHERE code = ? COLLATE NOCASE AND id <> ?")) {
            dup.setString(1, code);
            dup.setLong(2, a.id());
            try (ResultSet rs = dup.executeQuery()) {
                if (rs.next()) throw new IllegalArgumentException("Asset code '" + code + "' already exists.");
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }

        final String fCode = code;
        return svc.tx(c -> {
            if (a.id() == 0) {
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO fixed_assets(code, name, category, account_id, accum_account_id, expense_account_id,
                            acquisition_date, cost, salvage, useful_life_years, rate_percent, method, status, notes)
                        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                        """, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, fCode);
                    ps.setString(2, name);
                    ps.setString(3, a.category());
                    ps.setLong(4, a.accountId());
                    ps.setLong(5, a.accumAccountId());
                    ps.setLong(6, a.expenseAccountId());
                    ps.setString(7, a.acquisitionDate().toString());
                    ps.setDouble(8, Nums.round2(a.cost()));
                    ps.setDouble(9, Nums.round2(a.salvage()));
                    ps.setDouble(10, a.usefulLifeYears());
                    ps.setDouble(11, a.ratePercent());
                    ps.setString(12, sl ? FixedAsset.STRAIGHT_LINE : FixedAsset.REDUCING_BALANCE);
                    ps.setString(13, FixedAsset.ACTIVE);
                    ps.setString(14, a.notes());
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        return keys.getLong(1);
                    }
                }
            } else {
                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE fixed_assets SET code=?, name=?, category=?, account_id=?, accum_account_id=?,
                            expense_account_id=?, acquisition_date=?, cost=?, salvage=?, useful_life_years=?,
                            rate_percent=?, method=?, notes=? WHERE id=?
                        """)) {
                    ps.setString(1, fCode);
                    ps.setString(2, name);
                    ps.setString(3, a.category());
                    ps.setLong(4, a.accountId());
                    ps.setLong(5, a.accumAccountId());
                    ps.setLong(6, a.expenseAccountId());
                    ps.setString(7, a.acquisitionDate().toString());
                    ps.setDouble(8, Nums.round2(a.cost()));
                    ps.setDouble(9, Nums.round2(a.salvage()));
                    ps.setDouble(10, a.usefulLifeYears());
                    ps.setDouble(11, a.ratePercent());
                    ps.setString(12, sl ? FixedAsset.STRAIGHT_LINE : FixedAsset.REDUCING_BALANCE);
                    ps.setString(13, a.notes());
                    ps.setLong(14, a.id());
                    ps.executeUpdate();
                }
                return a.id();
            }
        });
    }

    public void deleteAsset(long id) {
        try {
            if (count("SELECT COUNT(*) FROM depreciation_entries WHERE asset_id = ?", id) > 0) {
                throw new IllegalArgumentException("This asset has posted depreciation and cannot be deleted. "
                        + "Dispose it instead.");
            }
            try (PreparedStatement ps = Database.get().prepareStatement("DELETE FROM fixed_assets WHERE id = ?")) {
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

    // ------------------------------------------------------------------ depreciation math

    public double postedDepreciation(long assetId) {
        return Nums.round2(postedMap().getOrDefault(assetId, 0.0));
    }

    private Map<Long, Double> postedMap() {
        Map<Long, Double> map = new HashMap<>();
        try (Statement st = Database.get().createStatement();
             ResultSet rs = st.executeQuery("SELECT asset_id, COALESCE(SUM(amount), 0) FROM depreciation_entries GROUP BY asset_id")) {
            while (rs.next()) map.put(rs.getLong(1), rs.getDouble(2));
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return map;
    }

    public List<DepEntry> depEntries(long assetId) {
        List<DepEntry> list = new ArrayList<>();
        try (PreparedStatement ps = Database.get().prepareStatement(
                "SELECT * FROM depreciation_entries WHERE asset_id = ? ORDER BY posting_date, id")) {
            ps.setLong(1, assetId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long vid = rs.getLong("voucher_id");
                    Long voucherId = rs.wasNull() ? null : vid;
                    list.add(new DepEntry(rs.getLong("id"), rs.getLong("asset_id"), voucherId,
                            LocalDate.parse(rs.getString("posting_date")), rs.getDouble("amount")));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return list;
    }

    /** Number of months depreciation is charged over, from the acquisition month through the month of asOf. */
    private int monthsInService(FixedAsset a, LocalDate asOf) {
        LocalDate end = asOf;
        if (a.disposed() && a.disposalDate() != null && a.disposalDate().isBefore(end)) end = a.disposalDate();
        if (end.isBefore(a.acquisitionDate())) return 0;
        int months = (end.getYear() - a.acquisitionDate().getYear()) * 12
                + (end.getMonthValue() - a.acquisitionDate().getMonthValue()) + 1;
        int lifeCap = a.usefulLifeYears() > 0 ? (int) Math.round(a.usefulLifeYears() * 12) : 0;
        if (a.straightLine()) {
            int life = (int) Math.round(a.usefulLifeYears() * 12);
            if (life > 0) months = Math.min(months, life);
        } else if (lifeCap > 0) {
            months = Math.min(months, lifeCap);
        }
        return Math.max(0, months);
    }

    /** Cumulative depreciation that should have been charged from acquisition through the end of asOf's month. */
    public double dueThrough(FixedAsset a, LocalDate asOf) {
        double base = Nums.round2(a.cost() - a.salvage());
        if (base <= 0) return 0;
        int months = monthsInService(a, asOf);
        if (months <= 0) return 0;

        if (a.straightLine()) {
            int life = (int) Math.round(a.usefulLifeYears() * 12);
            if (life <= 0) return 0;
            double monthly = base / life;
            return Nums.round2(Math.min(base, monthly * months));
        }

        double monthlyRate = a.ratePercent() / 100.0 / 12.0;
        if (monthlyRate <= 0) return 0;
        double book = a.cost();
        double acc = 0;
        for (int i = 0; i < months; i++) {
            double dep = book * monthlyRate;
            if (acc + dep > base) dep = base - acc;
            if (dep <= 0) break;
            book -= dep;
            acc += dep;
        }
        return Nums.round2(Math.min(base, acc));
    }

    // ------------------------------------------------------------------ register & preview

    public List<AssetRegisterRow> register(LocalDate asOf) {
        List<AssetRegisterRow> rows = new ArrayList<>();
        try (PreparedStatement ps = Database.get().prepareStatement("""
                SELECT a.*, COALESCE((SELECT SUM(d.amount) FROM depreciation_entries d
                                      WHERE d.asset_id = a.id AND d.posting_date <= ?), 0) AS dep_posted
                FROM fixed_assets a ORDER BY a.code COLLATE NOCASE
                """)) {
            ps.setString(1, asOf.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    FixedAsset a = map(rs);
                    double dep = Nums.round2(rs.getDouble("dep_posted"));
                    double bv = a.disposed() ? 0 : Nums.round2(a.cost() - dep);
                    rows.add(new AssetRegisterRow(a, dep, bv));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return rows;
    }

    /** Preview of the depreciation posting for active assets up to a date. Only assets with a posting amount are returned. */
    public List<DepPreview> depreciationPreview(LocalDate asOf) {
        List<DepPreview> result = new ArrayList<>();
        Map<Long, Double> posted = postedMap();
        for (FixedAsset a : assets()) {
            if (a.disposed()) continue;
            if (asOf.isBefore(a.acquisitionDate())) continue;
            double due = dueThrough(a, asOf);
            double p = Nums.round2(posted.getOrDefault(a.id(), 0.0));
            double posting = Nums.round2(due - p);
            if (posting > EPS) result.add(new DepPreview(a, p, due, posting));
        }
        return result;
    }

    /** Posts the depreciation for all active assets up to the given date as one journal voucher. */
    public DepPostResult postDepreciation(LocalDate asOf) {
        return svc.tx(c -> {
            List<DepPreview> previews = depreciationPreview(asOf);
            if (previews.isEmpty()) return new DepPostResult(0, 0, null, 0);

            Map<Long, Double> expenseByAccount = new TreeMap<>();
            Map<Long, Double> accumByAccount = new TreeMap<>();
            double total = 0;
            for (DepPreview p : previews) {
                expenseByAccount.merge(p.asset().expenseAccountId(), p.posting(), Double::sum);
                accumByAccount.merge(p.asset().accumAccountId(), p.posting(), Double::sum);
                total += p.posting();
            }
            total = Nums.round2(total);

            List<VoucherLine> lines = new ArrayList<>();
            double drTotal = 0;
            for (Map.Entry<Long, Double> e : expenseByAccount.entrySet()) {
                double amt = Nums.round2(e.getValue());
                if (amt <= 0) continue;
                lines.add(new VoucherLine(0, 0, e.getKey(), null, null, "Depreciation expense", amt, 0));
                drTotal += amt;
            }
            double crTotal = 0;
            for (Map.Entry<Long, Double> e : accumByAccount.entrySet()) {
                double amt = Nums.round2(e.getValue());
                if (amt <= 0) continue;
                lines.add(new VoucherLine(0, 0, e.getKey(), null, null, "Accumulated depreciation", 0, amt));
                crTotal += amt;
            }
            // Guard against rounding differences of a cent between the two sides
            double diff = Nums.round2(drTotal - crTotal);
            if (Math.abs(diff) >= EPS) {
                VoucherLine first = lines.get(0);
                if (diff > 0) {
                    lines.set(0, new VoucherLine(0, 0, first.accountId(), null, null, first.description(),
                            first.debit(), Nums.round2(first.credit() + diff)));
                } else {
                    lines.set(0, new VoucherLine(0, 0, first.accountId(), null, null, first.description(),
                            Nums.round2(first.debit() + diff), first.credit()));
                }
            }

            Voucher voucher = new Voucher(0, null, VoucherType.JOURNAL.code, asOf, "Depreciation",
                    "Depreciation up to " + asOf, lines);
            long voucherId = svc.saveVoucher(voucher);
            String voucherNo = svc.voucher(voucherId).no();

            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO depreciation_entries(asset_id, voucher_id, posting_date, amount) VALUES(?,?,?,?)")) {
                for (DepPreview p : previews) {
                    ps.setLong(1, p.asset().id());
                    ps.setLong(2, voucherId);
                    ps.setString(3, asOf.toString());
                    ps.setDouble(4, p.posting());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return new DepPostResult(previews.size(), total, voucherNo, voucherId);
        });
    }

    // ------------------------------------------------------------------ disposal

    /**
     * Disposes an asset: charges any remaining depreciation up to the disposal month, then posts
     * Dr Accumulated Depreciation, Dr Proceeds account, Cr Asset, and a gain or loss balance.
     */
    public DisposalResult dispose(long assetId, LocalDate date, double proceeds, long proceedsAccountId) {
        if (date == null) throw new IllegalArgumentException("Disposal date is required.");
        if (proceeds < 0) throw new IllegalArgumentException("Proceeds cannot be negative.");
        FixedAsset a = asset(assetId);
        if (a == null) throw new IllegalArgumentException("Asset not found.");
        if (a.disposed()) throw new IllegalArgumentException("Asset is already disposed.");
        if (date.isBefore(a.acquisitionDate())) {
            throw new IllegalArgumentException("Disposal date cannot be before the acquisition date.");
        }
        return svc.tx(c -> {
            double posted = postedDepreciation(assetId);
            double due = dueThrough(a, date);
            double extraDep = Nums.round2(due - posted);
            if (extraDep < 0) extraDep = 0;
            double accumAfter = Nums.round2(posted + extraDep);
            double nbv = Nums.round2(a.cost() - accumAfter);
            double gainLoss = Nums.round2(proceeds - nbv);

            long gainAcc = svc.defaultAccountId("gain_disposal");
            long lossAcc = svc.defaultAccountId("loss_disposal");
            if (gainLoss > EPS && gainAcc <= 0) throw new IllegalArgumentException("Set a Gain on Disposal default account in Settings.");
            if (gainLoss < -EPS && lossAcc <= 0) throw new IllegalArgumentException("Set a Loss on Disposal default account in Settings.");

            List<VoucherLine> lines = new ArrayList<>();
            if (extraDep > EPS) {
                // Charge the depreciation for the months between the last posting and the disposal month
                lines.add(new VoucherLine(0, 0, a.expenseAccountId(), null, null, "Depreciation up to disposal",
                        extraDep, 0));
                lines.add(new VoucherLine(0, 0, a.accumAccountId(), null, null, "Depreciation up to disposal",
                        0, extraDep));
            }
            if (accumAfter > EPS) {
                lines.add(new VoucherLine(0, 0, a.accumAccountId(), null, null, "Accumulated depreciation written off",
                        accumAfter, 0));
            }
            if (proceeds > EPS) {
                if (proceedsAccountId <= 0) throw new IllegalArgumentException("Select the account that receives the proceeds.");
                lines.add(new VoucherLine(0, 0, proceedsAccountId, null, null, "Disposal proceeds", Nums.round2(proceeds), 0));
            }
            lines.add(new VoucherLine(0, 0, a.accountId(), null, null, "Cost of asset disposed",
                    0, Nums.round2(a.cost())));
            if (gainLoss > EPS) {
                lines.add(new VoucherLine(0, 0, gainAcc, null, null, "Gain on disposal", 0, gainLoss));
            } else if (gainLoss < -EPS) {
                lines.add(new VoucherLine(0, 0, lossAcc, null, null, "Loss on disposal", -gainLoss, 0));
            }

            Voucher voucher = new Voucher(0, null, VoucherType.JOURNAL.code, date, a.code(),
                    "Disposal of fixed asset: " + a.name() + " (" + a.code() + ")", lines);
            long voucherId = svc.saveVoucher(voucher);
            String voucherNo = svc.voucher(voucherId).no();

            if (extraDep > EPS) {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO depreciation_entries(asset_id, voucher_id, posting_date, amount) VALUES(?,?,?,?)")) {
                    ps.setLong(1, assetId);
                    ps.setLong(2, voucherId);
                    ps.setString(3, date.toString());
                    ps.setDouble(4, extraDep);
                    ps.executeUpdate();
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE fixed_assets SET status = ?, disposal_date = ?, disposal_proceeds = ? WHERE id = ?")) {
                ps.setString(1, FixedAsset.DISPOSED);
                ps.setString(2, date.toString());
                ps.setDouble(3, Nums.round2(proceeds));
                ps.setLong(4, assetId);
                ps.executeUpdate();
            }
            return new DisposalResult(voucherNo, accumAfter, nbv, gainLoss);
        });
    }
}
