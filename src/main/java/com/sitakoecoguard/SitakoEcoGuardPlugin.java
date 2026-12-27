package com.sitakoecoguard;

import com.sitakoecoguard.database.EcoDatabase;
import com.sitakoecoguard.database.ShopLogsReader;
import com.sitakoecoguard.gui.EcoAuditGui;
import com.sitakoecoguard.monitor.BalanceMonitor;
import com.sitakoecoguard.util.FormatUtil;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class SitakoEcoGuardPlugin extends JavaPlugin implements CommandExecutor, TabCompleter {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private EcoDatabase database;
    private ShopLogsReader shopLogsReader;
    private BalanceMonitor balanceMonitor;
    private EcoAuditGui auditGui;
    private Economy economy;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        hookVault();
        if (economy == null) {
            // Re-attempt Vault hook 2s after boot in case economy provider registers late
            Bukkit.getScheduler().runTaskLater(this, this::hookVault, 40L);
        }

        this.database = new EcoDatabase(new File(getDataFolder(), "ecoguard.db"), getLogger());
        try {
            this.database.init();
        } catch (Exception e) {
            getLogger().severe("Failed to initialize EcoGuard SQLite DB: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        File shopDb = new File(getDataFolder().getParentFile(), "SitakoShop/shoplogs.db");
        this.shopLogsReader = new ShopLogsReader(shopDb, getLogger());
        this.balanceMonitor = new BalanceMonitor(this, database);
        this.auditGui = new EcoAuditGui(this);

        getServer().getPluginManager().registerEvents(balanceMonitor, this);
        getServer().getPluginManager().registerEvents(auditGui, this);

        PluginCommand cmd = getCommand("ecoaudit");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }

        getLogger().info("SitakoEcoGuard v" + getDescription().getVersion() + " enabled! Vault hooked: " + (economy != null));
    }

    @Override
    public void onDisable() {
        if (balanceMonitor != null) balanceMonitor.stop();
        if (database != null) database.close();
    }

    private void hookVault() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp != null) {
            this.economy = rsp.getProvider();
        }
    }

    public Economy getEconomy() {
        if (economy == null) hookVault();
        return economy;
    }

    public EcoDatabase getDatabase() { return database; }
    public ShopLogsReader getShopLogsReader() { return shopLogsReader; }
    public BalanceMonitor getBalanceMonitor() { return balanceMonitor; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("sitakoecoguard.admin")) {
            sender.sendMessage(MM.deserialize("<red>No permission.</red>"));
            return true;
        }
        if (args.length == 0) {
            if (sender instanceof Player p) {
                auditGui.open(p, EcoAuditGui.Tab.ALERTS);
            } else {
                sendSupplyChat(sender);
            }
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                reloadConfig();
                balanceMonitor.reloadSettings();
                sender.sendMessage(MM.deserialize("<green>✔ SitakoEcoGuard config & thresholds reloaded!</green>"));
            }
            case "alerts" -> {
                if (sender instanceof Player p) { auditGui.open(p, EcoAuditGui.Tab.ALERTS); return true; }
                Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                    var alerts = database.getRecentAlerts(10);
                    long now = System.currentTimeMillis();
                    sender.sendMessage(MM.deserialize("<gold><bold>=== Recent EcoGuard Alerts ===</bold></gold>"));
                    if (alerts.isEmpty()) sender.sendMessage(MM.deserialize("<green>No alerts recorded.</green>"));
                    for (var a : alerts) {
                        sender.sendMessage(MM.deserialize("<red>[" + a.severity() + "]</red> <white>" + a.playerName()
                                + "</white> <green>" + FormatUtil.signedMoney(a.deltaAmount()) + "</green> in " + a.windowMinutes()
                                + "m <gray>(" + FormatUtil.relativeTime(a.timestamp(), now) + ")</gray>"));
                    }
                });
            }
            case "top" -> {
                boolean day = args.length > 1 && args[1].equalsIgnoreCase("24h");
                if (sender instanceof Player p) {
                    auditGui.open(p, day ? EcoAuditGui.Tab.TOP_24H : EcoAuditGui.Tab.TOP_1H);
                    return true;
                }
                long since = System.currentTimeMillis() - (day ? 86_400_000L : 3_600_000L);
                Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                    var rows = database.getTopEarners(since, 10);
                    sender.sendMessage(MM.deserialize("<gold><bold>=== Top Earners (" + (day ? "24h" : "1h") + ") ===</bold></gold>"));
                    int rank = 1;
                    for (var r : rows) {
                        sender.sendMessage(MM.deserialize("<yellow>#" + (rank++) + "</yellow> <white>" + r.playerName()
                                + "</white> <green>" + FormatUtil.signedMoney(r.netGain()) + "</green> <gray>(Bal: "
                                + FormatUtil.money(r.endBalance()) + ")</gray>"));
                    }
                });
            }
            case "shop" -> {
                if (sender instanceof Player p) { auditGui.open(p, EcoAuditGui.Tab.SHOP_24H); return true; }
                long since = System.currentTimeMillis() - 86_400_000L;
                Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                    var items = shopLogsReader.getTopSoldItems(since, 10);
                    sender.sendMessage(MM.deserialize("<gold><bold>=== Top Sold Shop Items (24h) ===</bold></gold>"));
                    int rank = 1;
                    for (var si : items) {
                        sender.sendMessage(MM.deserialize("<yellow>#" + (rank++) + "</yellow> <aqua>" + si.displayName()
                                + "</aqua> <green>" + FormatUtil.money(si.totalEarned()) + "</green> <gray>(x" + si.totalAmount() + ")</gray>"));
                    }
                });
            }
            case "supply" -> sendSupplyChat(sender);
            case "player" -> {
                if (args.length < 2) {
                    sender.sendMessage(MM.deserialize("<red>Usage: /ecoaudit player <name></red>"));
                    return true;
                }
                String target = args[1];
                Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                    var alerts = database.getPlayerAlerts(target, 10);
                    long now = System.currentTimeMillis();
                    sender.sendMessage(MM.deserialize("<gold><bold>=== EcoGuard History: " + target + " ===</bold></gold>"));
                    if (alerts.isEmpty()) {
                        sender.sendMessage(MM.deserialize("<green>No suspicious spikes recorded for " + target + ".</green>"));
                    } else {
                        for (var a : alerts) {
                            sender.sendMessage(MM.deserialize("<red>[" + a.severity() + "]</red> <green>"
                                    + FormatUtil.signedMoney(a.deltaAmount()) + "</green> in " + a.windowMinutes()
                                    + "m -> Bal <yellow>" + FormatUtil.money(a.newBalance()) + "</yellow> <gray>("
                                    + FormatUtil.relativeTime(a.timestamp(), now) + ")</gray>"));
                        }
                    }
                });
            }
            default -> sender.sendMessage(MM.deserialize("<yellow>Usage: /ecoaudit [alerts|top [1h|24h]|shop|supply|player <name>|reload]</yellow>"));
        }
        return true;
    }

    private void sendSupplyChat(CommandSender sender) {
        balanceMonitor.triggerSupplyScan();
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            long now = System.currentTimeMillis();
            var latest = database.getLatestSupply();
            if (latest == null) {
                sender.sendMessage(MM.deserialize("<yellow>Scanning total server money supply... check again in a few seconds.</yellow>"));
                return;
            }
            var old = database.getOldestSupplySince(now - 86_400_000L);
            sender.sendMessage(MM.deserialize("<gold><bold>=== Server Money Supply ===</bold></gold>"));
            sender.sendMessage(MM.deserialize("<gray>Total Supply: <gold><bold>" + FormatUtil.money(latest.totalSupply())
                    + "</bold></gold> across <aqua>" + latest.trackedPlayers() + "</aqua> accounts</gray>"));
            if (old != null && old.totalSupply() > 0) {
                double diff = latest.totalSupply() - old.totalSupply();
                double pct = (diff / old.totalSupply()) * 100.0;
                sender.sendMessage(MM.deserialize(String.format("<gray>24h Net Change: <yellow>%s (%.2f%%)</yellow></gray>",
                        FormatUtil.signedMoney(diff), pct)));
            }
        });
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("sitakoecoguard.admin")) return Collections.emptyList();
        if (args.length == 1) {
            String pref = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String s : List.of("alerts", "top", "shop", "supply", "player", "reload")) {
                if (s.startsWith(pref)) out.add(s);
            }
            return out;
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            String pref = args[1].toLowerCase(Locale.ROOT);
            if (sub.equals("top")) {
                List<String> out = new ArrayList<>();
                for (String s : List.of("1h", "24h")) if (s.startsWith(pref)) out.add(s);
                return out;
            }
            if (sub.equals("player")) {
                List<String> out = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase(Locale.ROOT).startsWith(pref)) out.add(p.getName());
                }
                return out;
            }
        }
        return Collections.emptyList();
    }
}
