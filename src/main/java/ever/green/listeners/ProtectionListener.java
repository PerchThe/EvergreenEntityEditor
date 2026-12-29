package ever.green.listeners;

import ever.green.EntityEditor;
import ever.green.managers.EditorSessionManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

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

    private Player resolveEditorPlayer(Object source) {
        if (source instanceof Player p && sessionManager.isInEditorMode(p)) {
            return p;
        }
        if (source instanceof Projectile proj && proj.getShooter() instanceof Player p && sessionManager.isInEditorMode(p)) {
            return p;
        }
        return null;
    }

    public void registerEntityBreakProtection(Plugin plugin) {
        String[] candidateClasses = {
                "io.papermc.paper.event.entity.EntityBreakEvent",
                "org.bukkit.event.entity.EntityBreakEvent"
        };
        for (String className : candidateClasses) {
            try {
                Class<? extends Event> entityBreakClass = Class.forName(className).asSubclass(Event.class);
                java.lang.reflect.Method removerMethod = null;
                try {
                    removerMethod = entityBreakClass.getMethod("getRemover");
                } catch (NoSuchMethodException ignored) {
                    try {
                        removerMethod = entityBreakClass.getMethod("getPlayer");
                    } catch (NoSuchMethodException ignored2) {
                    }
                }
                final java.lang.reflect.Method cachedMethod = removerMethod;
                if (cachedMethod == null) continue;
                Bukkit.getPluginManager().registerEvent(
                        entityBreakClass,
                        this,
                        EventPriority.LOWEST,
                        (listener, event) -> {
                            if (!sessionManager.hasActiveEditors()) return;
                            if (!(event instanceof Cancellable cancellable)) return;
                            try {
                                Object remover = cachedMethod.invoke(event);
                                if (resolveEditorPlayer(remover) != null) {
                                    cancellable.setCancelled(true);
                                }
                            } catch (ReflectiveOperationException ignored) {
                            }
                        },
                        plugin,
                        false
                );
            } catch (ClassNotFoundException ignored) {
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onProjectileOrEditorDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Projectile proj
                && proj.getShooter() instanceof Player p
                && sessionManager.isInEditorMode(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHangingBreakByEntity(HangingBreakByEntityEvent event) {
        if (resolveEditorPlayer(event.getRemover()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onVehicleDamage(VehicleDamageEvent event) {
        if (resolveEditorPlayer(event.getAttacker()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        if (resolveEditorPlayer(event.getAttacker()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (event.getPlayer() != null && sessionManager.isInEditorMode(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockBreak(BlockBreakEvent event) {
        if (sessionManager.isInEditorMode(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        if (sessionManager.isInEditorMode(event.getPlayer())) {
            event.setCancelled(true);
        }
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
        if (m == Material.CHEST || m == Material.TRAPPED_CHEST || m == Material.BARREL || m == Material.SHULKER_BOX) return true;
        String name = m.name();
        return name.endsWith("_SHULKER_BOX") || name.endsWith("COPPER_CHEST");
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

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void blockQuickShopCommands(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (!sessionManager.isInEditorMode(p)) return;

        String msg = event.getMessage().trim().toLowerCase(Locale.ENGLISH);
        if (!msg.startsWith("/")) return;
        String[] parts = msg.substring(1).split("\\s+");
        if (parts.length < 1) return;

        String rawBase = parts[0];
        String base = rawBase.contains(":") ? rawBase.substring(rawBase.indexOf(':') + 1) : rawBase;

        // Block conflicting editor/ArtMap commands while in /ee
        if (rawBase.startsWith("evergreendisplayentities:")
                || rawBase.startsWith("perchdisplayentities:")
                || rawBase.startsWith("displayentities:")
                || rawBase.startsWith("artmap:")
                || base.equals("de")
                || base.equals("displayentities")
                || base.equals("displayentity")
                || base.equals("art")
                || base.equals("artmap")) {
            event.setCancelled(true);
            p.sendMessage("§cExit /ee editor mode before using that command.");
            return;
        }

        if (parts.length < 2) return;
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