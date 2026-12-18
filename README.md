# HisabX — Simple Desktop Accounting & Bookkeeping

HisabX is a small, easy-to-use desktop bookkeeping app for a single company.
You enter vouchers (Receipt, Payment, Contra, Journal, Sales Invoice, Purchase Bill) and the
financial statements, receivable/payable aging schedules and fixed asset register are generated
automatically from those vouchers.

Built with **Java 21 + JavaFX 21** and an embedded **SQLite** database — no server, no setup.

## Windows .exe (Windows 10 / 11)

Pre-built artifacts are in `dist\` (a full JDK/JavaFX runtime is bundled — nothing else needs to be installed):

| File | What it is |
| --- | --- |
| `dist\HisabX-1.0.0.exe` | Installer: per-user install to `%LOCALAPPDATA%\HisabX`, Start Menu + Desktop shortcuts, uninstaller in Windows Settings → Apps |
| `dist\HisabX\HisabX.exe` | Portable app folder — double-click to run, no installation |
| `dist\HisabX-1.0.0-portable.zip` | Zipped portable folder for copying to another PC / USB drive |

Rebuild after code changes:

```bat
powershell -ExecutionPolicy Bypass -File packaging\build-windows.ps1
```

The script runs the tests and Maven build, generates the icon (if missing), builds the portable
app image and zip with `jpackage`, downloads WiX Toolset 3.11 into `target\wix` if needed and
builds the installer `.exe`. Add `-SkipTests` or `-PortableOnly` to skip the tests or the installer.

The installed/portable app stores its data in `%USERPROFILE%\.hisabx\hisabx.db`, the same as when
run from Maven.

## Run from source

Requirements: JDK 21 (the project ships with the Maven wrapper, so Maven itself is not needed).

```bat
set JAVA_HOME=C:\Program Files\Java\jdk-21.0.13.0.3
mvnw.cmd javafx:run
```

Or run `com.example.hisabx.Launcher` from your IDE (IntelliJ / VS Code).

The database is created automatically on first run at
`%USERPROFILE%\.hisabx\hisabx.db`. Override with `-Dhisabx.db=<path/to/file.db>`
(e.g. `set JAVA_TOOL_OPTIONS=-Dhisabx.db=D:\data\books.db`).

## First steps

1. **Settings** → enter company name, currency symbol (default ৳), fiscal year start month, and check
   the default accounts (cash, bank, receivables, payables, sales, purchases, depreciation, etc.).
2. **Parties** → add customers / suppliers (they are also created automatically when you type a new
   name on a Receivable/Payable voucher line).
3. **Vouchers → + New Voucher** (or the Dashboard quick actions) → pick a type, fill in the lines.
   Templates pre-fill the usual accounts:
   - **Receipt**: Dr Cash/Bank, Cr Accounts Receivable (enter the customer and due date on the AR line)
   - **Payment**: Dr Accounts Payable, Cr Cash/Bank
   - **Contra**: Dr Bank, Cr Cash (cash transfer)
   - **Journal**: two blank lines
   - **Sales Invoice**: Dr Accounts Receivable (due in 30 days), Cr Sales
   - **Purchase Bill**: Dr Purchases, Cr Accounts Payable (due in 30 days)
   Debit and credit must balance; totals and the difference are shown live. `Ctrl+S` saves, `Esc` closes.
4. **Fixed Assets** → add assets (straight line by useful life, or reducing balance by annual rate),
   optionally posting the acquisition entry in the same step. **Post Depreciation** charges monthly
   depreciation (acquisition month inclusive) and creates one journal voucher. **Dispose** charges any
   remaining depreciation up to the disposal month and posts the disposal with gain/loss.

## Reports (generated automatically)

| Report | Notes |
| --- | --- |
| Trial Balance | as of a date, with balance check |
| Profit & Loss | for a period, grouped income/expenses, net profit or loss |
| Balance Sheet | as of a date; unclosed profit for the period is included in equity |
| Cash Flow (direct method) | operating / investing / financing activities with opening & closing cash |
| Receivable Aging | per-customer buckets Current, 1–30, 31–60, 61–90, 90+, plus advances; select a customer for bill-wise detail |
| Payable Aging | same for suppliers |
| General Ledger | any account, with opening/closing balance and running Dr/Cr balance |
| Fixed Asset Register | cost, accumulated depreciation, net book value, method, status |

Every report can be exported to CSV (UTF-8, opens cleanly in Excel).

## Data & backup

Single SQLite file in your home folder (`~/.hisabx/hisabx.db`). **Settings → Backup Database…**
creates a consistent copy with `VACUUM INTO`; any file copy of the database while the app is closed
is also a valid backup.

## Project layout

```
src/main/java/com/example/hisabx/
  Launcher.java, App.java, Ctx.java        app entry, window, cached settings
  model/                                  Account, Party, Voucher, VoucherLine, FixedAsset, DepEntry, Reports
  db/Database.java                        SQLite schema, seed chart of accounts & settings, backup
  service/AccountingService.java          accounts, parties, vouchers, validation, transactions
  service/ReportService.java              trial balance, P&L, balance sheet, cash flow, ledger, aging
  service/AssetService.java               asset register, depreciation posting, disposal
  ui/                                     MainShell, Dashboard, Vouchers, VoucherDialog, Accounts,
                                          Parties, Fixed Assets, Reports, Settings, Ui helpers
src/main/resources/com/example/hisabx/styles.css
src/test/java/...                         service/accounting tests + JavaFX UI smoke test
```

## Tests

```bat
set JAVA_HOME=C:\Program Files\Java\jdk-21.0.13.0.3
mvnw.cmd test
```

12 tests cover double-entry voucher validation and numbering, trial balance / P&L / balance sheet,
cash-flow reconciliation, general ledger running balances, FIFO receivable & payable aging with buckets
and advances, straight-line and reducing-balance depreciation (idempotent posting, salvage cap),
asset disposal with gain/loss, voucher edit/delete, delete guards, and a JavaFX smoke test that renders
every view, every report tab and every voucher dialog type.
