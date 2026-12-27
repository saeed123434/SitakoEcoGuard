# SitakoEcoGuard

> Live Economy Watchdog, anti-exploit monitor, and staff Audit GUI for TakoMC (Paper 1.20.1).

**Version:** `1.0.0` · **Platform:** `Paper 1.20+` · **Java:** `17+` · **Source Files:** `7 main / 1 test`

---

## How It Works

Continuously monitors Vault economy inflows, sudden balance spikes, and suspicious transaction velocity. Alerts staff in real time and exposes an interactive `/ecoaudit` GUI to review flagged players, inspect balance anomalies, and catch dupe/shop exploits early.

## Key Features

- Real-time Vault balance spike and velocity anomaly detection.
- Interactive `/ecoaudit` staff review GUI and structured audit log.
- Configurable alert thresholds and anti-exploit safeguards.

## Commands

| Command | Usage | Description |
| :--- | :--- | :--- |
| `/ecoaudit` | `/ecoaudit [alerts|top|shop|supply|player <name>|reload]` | Open the SitakoEcoGuard Economy Audit GUI or inspect alerts and earners |

## Permissions

| Permission Node | Default | Description |
| :--- | :---: | :--- |
| `sitakoecoguard.admin` | `op` | Full access to /ecoaudit GUI and commands |
| `sitakoecoguard.alerts` | `op` | Receive real-time economy spike alerts in chat |
| `sitakoecoguard.exempt` | `false` | Exempt player from economy spike alerts |

## Configuration & Integrations

- SQLite (`data.db` / WAL mode)
- Vault API
- Optional integrations: `Vault`, `SitakoShop`, `SitakoEssentials`
- `config.yml` sections: `monitoring`, `discord`

## Build & Installation

```bash
mvn clean package
```

1. Copy the compiled JAR from `target/` into your server's `plugins/` folder.
2. Restart the server to generate default configuration files.

---

*Part of the **TakoMC / Sitako** custom Minecraft plugin suite.*
