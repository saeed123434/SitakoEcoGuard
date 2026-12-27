package com.sitakoecoguard.database;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Read-only query bridge into SitakoShop's WAL shoplogs.db to surface the
 * highest-volume sold items & top shop sellers inside /ecoaudit.
 */
public final class ShopLogsReader {

    public record TopShopItem(String material, String displayName, String categoryId, int totalAmount, int txCount, double totalEarned) {}

    private final File shopDbFile;
    private final Logger logger;

    public ShopLogsReader(File shopDbFile, Logger logger) {
        this.shopDbFile = shopDbFile;
        this.logger = logger;
    }

    public List<TopShopItem> getTopSoldItems(long sinceMillis, int limit) {
        List<TopShopItem> out = new ArrayList<>();
        if (shopDbFile == null || !shopDbFile.exists()) return out;
        String url = "jdbc:sqlite:" + shopDbFile.getAbsolutePath();
        String sql = """
                SELECT material, display_name, category_id, SUM(amount) AS qty, COUNT(*) AS txs, SUM(total_price) AS earned
                FROM shop_transactions
                WHERE action != 'BUY' AND timestamp >= ?
                GROUP BY material, display_name, category_id
                ORDER BY earned DESC
                LIMIT ?
                """;
        try (Connection conn = DriverManager.getConnection(url);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, sinceMillis);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new TopShopItem(
                            rs.getString(1),
                            rs.getString(2),
                            rs.getString(3),
                            rs.getInt(4),
                            rs.getInt(5),
                            rs.getDouble(6)
                    ));
                }
            }
        } catch (Exception e) {
            if (logger != null) {
                logger.log(Level.FINE, "Could not read SitakoShop shoplogs.db: " + e.getMessage());
            }
        }
        return out;
    }
}
