<div dir="rtl">

# SitakoEcoGuard 🇮🇷

> نگهبان زنده اقتصاد سرور، تشخیص اکسپلویت و منوی بازرسی ادمین برای TakoMC (Paper 1.20.1)

**نسخه:** `1.0.0` · **پلتفرم:** `Paper 1.20+` · **جاوا:** `17+` · **فایل‌های سورس:** `7 اصلی / 1 تست`

---

## نحوه کارکرد پلاگین

تغییرات ناگهانی پول و جریان تراکنش‌های Vault را به‌صورت زنده پایش می‌کند. در صورت مشاهده رشد غیرعادی موجودی یا مشکوک به باگ دوپ، فوراً به استف هشدار می‌دهد و از طریق منوی `/ecoaudit` امکان بررسی دقیق بازیکنان و تاریخچه مالی را فراهم می‌کند.

## ویژگی‌های کلیدی

- پایش لحظه‌ای جهش‌های غیرعادی پول در اقتصاد Vault.
- منوی بازرسی استف `/ecoaudit` با گزارش‌های دقیق و قابل پیگیری.
- تنظیمات انعطاف‌پذیر برای آستانه هشدار و جلوگیری از تخریب اقتصاد.

## دستورات (Commands)

| دستور | نحوه استفاده | توضیح |
| :--- | :--- | :--- |
| `/ecoaudit` | `/ecoaudit [alerts|top|shop|supply|player <name>|reload]` | Open the SitakoEcoGuard Economy Audit GUI or inspect alerts and earners |

## دسترسی‌ها (Permissions)

| نود دسترسی | پیش‌فرض | توضیح |
| :--- | :---: | :--- |
| `sitakoecoguard.admin` | `op` | Full access to /ecoaudit GUI and commands |
| `sitakoecoguard.alerts` | `op` | Receive real-time economy spike alerts in chat |
| `sitakoecoguard.exempt` | `false` | Exempt player from economy spike alerts |

## تنظیمات و پیش‌نیازها

- دیتابیس سبک و سریع **SQLite** (حالت WAL)
- اتصال به **Vault API**
- ادغام‌های اختیاری: `Vault`، `SitakoShop`، `SitakoEssentials`
- بخش‌های `config.yml`: `monitoring`، `discord`

## بیلد و نصب (Build & Install)

</div>

```bash
mvn clean package
```

<div dir="rtl">

1. فایل `.jar` ساخته‌شده را از پوشه `target/` به پوشه `plugins/` سرور خود منتقل کنید.
2. سرور را ری‌استارت کنید تا فایل‌های تنظیمات پیش‌فرض ساخته شوند.

---

ساخته‌شده با ❤️ توسط **saeed1234** 🇮🇷 — توسعه‌دهنده پلاگین‌های اختصاصی ماینکرفت (**TakoMC / Sitako**)

</div>
