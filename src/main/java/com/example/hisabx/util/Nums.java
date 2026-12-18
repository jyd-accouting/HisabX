package com.example.hisabx.util;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Number helpers shared by services and the UI. All monetary values are kept to 2 decimals. */
public final class Nums {

    private Nums() {
    }

    public static double round2(double v) {
        if (v == 0) return 0;
        return Math.round(v * 100.0) / 100.0;
    }

    /** Formats with thousands separators and exactly two decimals, e.g. 1,234.50 (negative as -1,234.50). */
    public static String fmt(double v) {
        double r = round2(v);
        if (r == 0) r = 0; // avoid "-0.00"
        DecimalFormat df = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        return df.format(r);
    }

    /** Parses a user-entered amount; blank means zero. Throws NumberFormatException on bad input. */
    public static double parse(String s) {
        if (s == null || s.isBlank()) return 0;
        String clean = s.trim().replace(",", "").replace(" ", "");
        double d = Double.parseDouble(clean);
        if (Double.isNaN(d) || Double.isInfinite(d)) throw new NumberFormatException("Invalid number");
        if (d < 0) throw new NumberFormatException("Amount cannot be negative");
        return round2(d);
    }
}
