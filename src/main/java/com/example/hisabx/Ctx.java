package com.example.hisabx;

import com.example.hisabx.service.AccountingService;

import java.time.LocalDate;

/** Cached company preferences, reloaded after settings change. */
public final class Ctx {

    private static String companyName = "My Company";
    private static String currency = "\u09F3";
    private static int fyStartMonth = 1;

    private Ctx() {
    }

    public static void reload() {
        AccountingService svc = new AccountingService();
        companyName = svc.setting("company.name", "My Company");
        if (companyName == null || companyName.isBlank()) companyName = "My Company";
        currency = svc.setting("currency.symbol", "\u09F3");
        if (currency == null) currency = "";
        try {
            fyStartMonth = Integer.parseInt(svc.setting("fy.start.month", "1").trim());
        } catch (NumberFormatException e) {
            fyStartMonth = 1;
        }
        if (fyStartMonth < 1 || fyStartMonth > 12) fyStartMonth = 1;
    }

    public static String companyName() {
        return companyName;
    }

    public static String currency() {
        return currency;
    }

    public static int fyStartMonth() {
        return fyStartMonth;
    }

    /** First day of the fiscal year that contains the reference date. */
    public static LocalDate fiscalStart(LocalDate ref) {
        int year = ref.getMonthValue() >= fyStartMonth ? ref.getYear() : ref.getYear() - 1;
        return LocalDate.of(year, fyStartMonth, 1);
    }

    public static LocalDate today() {
        return LocalDate.now();
    }
}
