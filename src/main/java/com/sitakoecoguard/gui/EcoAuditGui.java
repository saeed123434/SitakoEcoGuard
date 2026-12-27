package com.sitakoecoguard.gui;

import com.sitakoecoguard.SitakoEcoGuardPlugin;
import com.sitakoecoguard.database.EcoDatabase;
import com.sitakoecoguard.database.ShopLogsReader;
import com.sitakoecoguard.util.FormatUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;

public final class EcoAuditGui implements Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    public enum Tab {
        ALERTS,
        TOP_1H,
        TOP_24H,
        SHOP_24H
    }

    public static final class Holder implements InventoryHolder {
        private final Tab tab;
        private Inventory inv;

        public Holder(Tab tab) {
            this.tab = tab;
        }

        public Tab getTab() { return tab; }
        @Override public Inventory getInventory() { return inv; }
        public void setInventory(Inventory inv) { this.inv = inv; }
    }

    private final SitakoEcoGuardPlugin plugin;

    public EcoAuditGui(SitakoEcoGuardPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player player, Tab tab) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            long now = System.currentTimeMillis();
            EcoDatabase db = plugin.getDatabase();
            EcoDatabase.SupplyRow latestSupply = db.getLatestSupply();
            EcoDatabase.SupplyRow oldSupply = db.getOldestSupplySince(now - 86_400_000L);
            List<EcoDatabase.AlertRow> alerts = db.getRecentAlerts(28);
            List<EcoDatabase.EarnerRow> top1h = db.getTopEarners(now - 3_600_000L, 28);
            List<EcoDatabase.EarnerRow> top24h = db.getTopEarners(now - 86_400_000L, 28);
            List<ShopLogsReader.TopShopItem> shopItems = plugin.getShopLogsReader().getTopSoldItems(now - 86_400_000L, 28);

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                String titleStr = switch (tab) {
                    case ALERTS -> "<dark_gray>⚠ <gradient:#ff5555:#ffaa00><bold>ECOGUARD • ALERTS</bold></gradient>";
                    case TOP_1H -> "<dark_gray>⚡ <gradient:#00ff87:#60efff><bold>ECOGUARD • TOP 1H</bold></gradient>";
                    case TOP_24H -> "<dark_gray>⚡ <gradient:#ffd700:#ffaa00><bold>ECOGUARD • TOP 24H</bold></gradient>";
                    case SHOP_24H -> "<dark_gray>✦ <gradient:#b06ab3:#4568dc><bold>ECOGUARD • SHOP 24H</bold></gradient>";
                };
                Holder holder = new Holder(tab);
                Inventory inv = Bukkit.createInventory(holder, 54, MM.deserialize(titleStr));
                holder.setInventory(inv);

                ItemStack border = item(Material.BLACK_STAINED_GLASS_PANE, "<dark_gray> </dark_gray>", List.of());
                for (int i = 0; i < 54; i++) {
                    if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) inv.setItem(i, border);
                }

                // Top navigation & summary bar
                inv.setItem(1, tabItem(Material.REDSTONE_TORCH, "<red><bold>Spike Alerts</bold></red>",
                        List.of("<gray>Recent suspicious balance spikes</gray>", "<gray>Recorded: <yellow>" + alerts.size() + "</yellow></gray>"), tab == Tab.ALERTS));
                inv.setItem(2, tabItem(Material.GOLD_INGOT, "<green><bold>Top Earners (1h)</bold></green>",
                        List.of("<gray>Highest net gains in last hour</gray>"), tab == Tab.TOP_1H));
                inv.setItem(3, tabItem(Material.DIAMOND, "<gold><bold>Top Earners (24h)</bold></gold>",
                        List.of("<gray>Highest net gains in last 24h</gray>"), tab == Tab.TOP_24H));
                inv.setItem(5, tabItem(Material.CHEST, "<light_purple><bold>Top Sold Shop Items (24h)</bold></light_purple>",
                        List.of("<gray>Spot broken farm prices instantly</gray>"), tab == Tab.SHOP_24H));

                // Total Money Supply Card (slot 4)
                List<String> supplyLore = new ArrayList<>();
                if (latestSupply != null) {
                    supplyLore.add("<gray>Total Supply: <gold><bold>" + FormatUtil.money(latestSupply.totalSupply()) + "</bold></gold></gray>");
                    supplyLore.add("<gray>Active Accounts: <aqua>" + latestSupply.trackedPlayers() + "</aqua></gray>");
                    if (oldSupply != null && oldSupply.totalSupply() > 0) {
                        double diff = latestSupply.totalSupply() - oldSupply.totalSupply();
                        double pct = (diff / oldSupply.totalSupply()) * 100.0;
                        String col = diff >= 0 ? "<red>" : "<green>";
                        supplyLore.add(String.format("<gray>24h Change: %s%s (%.2f%%)</gray>", col, FormatUtil.signedMoney(diff), pct));
                    }
                    supplyLore.add("<dark_gray>Updated " + FormatUtil.relativeTime(latestSupply.timestamp(), now) + "</dark_gray>");
                } else {
                    supplyLore.add("<gray>Calculating initial server money supply...</gray>");
                }
                supplyLore.add("<yellow>▶ Click to trigger fresh supply scan</yellow>");
                inv.setItem(4, item(Material.NETHER_STAR, "<gradient:#ffd700:#ffaa00><bold>SERVER MONEY SUPPLY</bold></gradient>", supplyLore));

                inv.setItem(7, item(Material.COMPASS, "<aqua><bold>Refresh View</bold></aqua>", List.of("<gray>Reload live data</gray>")));

                // Fill content slots (rows 1..4, cols 1..7 -> 28 slots)
                int[] slots = contentSlots();
                switch (tab) {
                    case ALERTS -> {
                        if (alerts.isEmpty()) {
                            inv.setItem(22, item(Material.LIME_DYE, "<green><bold>No Economy Alerts!</bold></green>",
                                    List.of("<gray>No suspicious balance spikes detected.</gray>")));
                        } else {
                            for (int i = 0; i < Math.min(alerts.size(), slots.length); i++) {
                                EcoDatabase.AlertRow a = alerts.get(i);
                                boolean crit = "CRITICAL".equalsIgnoreCase(a.severity());
                                Material mat = crit ? Material.RED_CONCRETE : Material.ORANGE_CONCRETE;
                                inv.setItem(slots[i], item(mat,
                                        (crit ? "<red><bold>⚠ " : "<gold><bold>! ") + a.playerName() + "</bold>",
                                        List.of(
                                                "<gray>Severity: " + (crit ? "<red>CRITICAL</red>" : "<gold>WARNING</gold>") + "</gray>",
                                                "<gray>Gain: <green><bold>" + FormatUtil.signedMoney(a.deltaAmount()) + "</bold></green> in " + a.windowMinutes() + "m</gray>",
                                                "<gray>Balance: <yellow>" + FormatUtil.money(a.newBalance()) + "</yellow></gray>",
                                                "<gray>Reason: <white>" + a.reason() + "</white></gray>",
                                                "<dark_gray>" + FormatUtil.relativeTime(a.timestamp(), now) + "</dark_gray>"
                                        )));
                            }
                        }
                    }
                    case TOP_1H, TOP_24H -> {
                        List<EcoDatabase.EarnerRow> rows = (tab == Tab.TOP_1H) ? top1h : top24h;
                        if (rows.isEmpty()) {
                            inv.setItem(22, item(Material.PAPER, "<gray>No positive earners recorded yet</gray>",
                                    List.of("<dark_gray>Snapshots collect every 30s.</dark_gray>")));
                        } else {
                            for (int i = 0; i < Math.min(rows.size(), slots.length); i++) {
                                EcoDatabase.EarnerRow r = rows.get(i);
                                inv.setItem(slots[i], playerHead(r.playerName(),
                                        "<gold>#" + (i + 1) + " <white><bold>" + r.playerName() + "</bold></white>",
                                        List.of(
                                                "<gray>Net Gain: <green><bold>" + FormatUtil.signedMoney(r.netGain()) + "</bold></green></gray>",
                                                "<gray>Start Bal: <yellow>" + FormatUtil.money(r.startBalance()) + "</yellow></gray>",
                                                "<gray>Latest Bal: <yellow>" + FormatUtil.money(r.endBalance()) + "</yellow></gray>"
                                        )));
                            }
                        }
                    }
                    case SHOP_24H -> {
                        if (shopItems.isEmpty()) {
                            inv.setItem(22, item(Material.BARRIER, "<gray>No SitakoShop sells in last 24h</gray>", List.of()));
                        } else {
                            for (int i = 0; i < Math.min(shopItems.size(), slots.length); i++) {
                                ShopLogsReader.TopShopItem si = shopItems.get(i);
                                Material mat = Material.matchMaterial(si.material());
                                if (mat == null || !mat.isItem()) mat = Material.PAPER;
                                inv.setItem(slots[i], item(mat,
                                        "<gold>#" + (i + 1) + " <aqua><bold>" + si.displayName() + "</bold></aqua>",
                                        List.of(
                                                "<gray>Total Paid Out: <green><bold>" + FormatUtil.money(si.totalEarned()) + "</bold></green></gray>",
                                                "<gray>Total Quantity: <yellow>" + si.totalAmount() + "</yellow> (" + si.txCount() + " sells)</gray>",
                                                "<gray>Category: <white>" + si.categoryId() + "</white></gray>"
                                        )));
                            }
                        }
                    }
                }

                player.openInventory(inv);
            });
        });
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player p)) return;
        int slot = event.getRawSlot();
        if (slot == 1) { playClick(p); open(p, Tab.ALERTS); }
        else if (slot == 2) { playClick(p); open(p, Tab.TOP_1H); }
        else if (slot == 3) { playClick(p); open(p, Tab.TOP_24H); }
        else if (slot == 5) { playClick(p); open(p, Tab.SHOP_24H); }
        else if (slot == 7) { playClick(p); open(p, holder.getTab()); }
        else if (slot == 4) {
            playClick(p);
            plugin.getBalanceMonitor().triggerSupplyScan();
            p.sendMessage(MM.deserialize("<green>✔ Triggered fresh server money supply scan! Refresh in a few seconds.</green>"));
        }
    }

    private static void playClick(Player p) {
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.15f);
    }

    private static int[] contentSlots() {
        int[] out = new int[28];
        int idx = 0;
        for (int row = 1; row <= 4; row++) {
            for (int col = 1; col <= 7; col++) {
                out[idx++] = row * 9 + col;
            }
        }
        return out;
    }

    private static ItemStack tabItem(Material mat, String name, List<String> lore, boolean active) {
        List<String> fullLore = new ArrayList<>(lore);
        fullLore.add(active ? "<green>● Currently Viewing</green>" : "<yellow>▶ Click to open</yellow>");
        return item(mat, (active ? "<green>▸ " : "") + name, fullLore);
    }

    private static ItemStack item(Material mat, String name, List<String> lore) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(MM.deserialize("<!italic>" + name));
            if (!lore.isEmpty()) {
                List<Component> lines = new ArrayList<>();
                for (String l : lore) lines.add(MM.deserialize("<!italic>" + l));
                meta.lore(lines);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private static ItemStack playerHead(String playerName, String name, List<String> lore) {
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) stack.getItemMeta();
        if (meta != null) {
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(playerName));
            meta.displayName(MM.deserialize("<!italic>" + name));
            List<Component> lines = new ArrayList<>();
            for (String l : lore) lines.add(MM.deserialize("<!italic>" + l));
            meta.lore(lines);
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
