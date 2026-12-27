package ever.green.listeners;

import ever.green.EntityEditor;
import ever.green.managers.EditorSessionManager;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;

public class ProtectionListener implements Listener {

    private final EditorSessionManager sessionManager;
    private final HashMap<UUID, SpamTracker> shopSpamTrackers = new HashMap<>();

    private static class SpamTracker {
        int count = 0;
        long lastAttempt = 0;
    }

    public ProtectionListener(EntityEditor plugin) {
        this.sessionManager = plugin.getSessionManager();
    }

    private boolean shouldSendShopWarning(Player player) {
        long now = System.currentTimeMillis();
        SpamTracker tracker = shopSpamTrackers.computeIfAbsent(player.getUniqueId(), k -> new SpamTracker());
        if (now - tracker.lastAttempt > 300_000L) {
            tracker.count = 0;
        }
        tracker.lastAttempt = now;
        tracker.count++;
        return tracker.count % 10 == 1;
    }

    private boolean isShopContainer(Material m) {
        if (m == Material.CHEST || m == Material.TRAPPED_CHEST || m == Material.BARREL) return true;
        return m.name().endsWith("_SHULKER_BOX");
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void blockShopContainerClicks(PlayerInteractEvent event) {
        Player p = event.getPlayer();
        if (!sessionManager.isInEditorMode(p)) return;
        Action a = event.getAction();
        if (a != Action.LEFT_CLICK_BLOCK && a != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getClickedBlock() == null) return;

        if (isShopContainer(event.getClickedBlock().getType())) {
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setUseItemInHand(Event.Result.DENY);
            event.setCancelled(true);
            if (shouldSendShopWarning(p)) {
                p.sendMessage("§cShops are disabled while you are in editor mode.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void blockQuickShopCommands(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (!sessionManager.isInEditorMode(p)) return;

        String msg = event.getMessage().trim().toLowerCase(Locale.ENGLISH);
        if (!msg.startsWith("/")) return;
        String[] parts = msg.substring(1).split("\\s+");
        if (parts.length < 2) return;

        String base = parts[0];
        String sub = parts[1];

        boolean quickShopAlias = base.equals("qs") || base.equals("chestshop") || base.equals("quickshop") || base.equals("cs");
        if (quickShopAlias && (sub.equals("create") || sub.equals("buy") || sub.equals("sell"))) {
            event.setCancelled(true);
            if (shouldSendShopWarning(p)) {
                p.sendMessage("§cQuickShop commands are disabled while you are in editor mode.");
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (sessionManager.isInEditorMode(player)) {
            // Clear editor tool items from drops and restore the player's real inventory.
            // Do NOT clear player.getInventory() here so grave plugins (EvergreenGraves at HIGHEST)
            // can read the restored inventory and save it into the grave.
            event.getDrops().clear();

            sessionManager.exitEditorMode(player);

            if (!event.getKeepInventory()) {
                for (ItemStack item : player.getInventory().getContents()) {
                    if (item != null && item.getType() != Material.AIR) {
                        event.getDrops().add(item.clone());
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        shopSpamTrackers.remove(player.getUniqueId());
        if (sessionManager.isInEditorMode(player)) {
            sessionManager.exitEditorMode(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemDrop(PlayerDropItemEvent event) {
        if (sessionManager.isInEditorMode(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    // FIX: The "Hoover" Exploit
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && sessionManager.isInEditorMode(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOffHandSwap(PlayerSwapHandItemsEvent event) {
        if (sessionManager.isInEditorMode(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player && sessionManager.isInEditorMode(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && sessionManager.isInEditorMode(player)) {
            event.setCancelled(true);
        }
    }
}