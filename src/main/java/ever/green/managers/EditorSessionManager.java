package ever.green.managers;

import ever.green.EntityEditor;
import ever.green.utils.ColorUtil;
import ever.green.utils.EditorState;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.ElderGuardian;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Giant;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Wither;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class EditorSessionManager {

    public static final NamespacedKey EDITOR_ACTIVE_KEY = new NamespacedKey("evergreen", "editor_active");
    public static final String EDITOR_TAG = "ee";
    private static final NamespacedKey GRAVE_ENTITY_KEY = new NamespacedKey("evergreengraves", "grave_entity");

    private final EntityEditor plugin;
    private final HotbarManager hotbarManager;
    private final LanguageManager lang;

    private final Map<UUID, ItemStack[]> savedInventories = new HashMap<>();
    private final Map<UUID, Entity> activeSelections = new HashMap<>();
    private final Map<UUID, EditorState> currentStates = new HashMap<>();
    private final Map<UUID, BukkitTask> particleTasks = new HashMap<>();

    public enum Axis { X, Y, Z }
    private final Map<UUID, Axis> activeAxes = new HashMap<>();

    public EditorSessionManager(EntityEditor plugin) {
        this.plugin = plugin;
        this.lang = plugin.getLang();
        this.hotbarManager = new HotbarManager(plugin);
    }

    public boolean isInOtherEditor(Player player) {
        if (player == null) return false;
        String activeTag = player.getPersistentDataContainer().get(EDITOR_ACTIVE_KEY, PersistentDataType.STRING);
        if (activeTag != null && !EDITOR_TAG.equals(activeTag)) {
            return true;
        }
        return !isInEditorMode(player) && player.hasMetadata("evergreen_editor_active");
    }

    public void clearStaleEditorLock(Player player) {
        if (player == null || isInEditorMode(player)) return;
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        String activeTag = pdc.get(EDITOR_ACTIVE_KEY, PersistentDataType.STRING);
        if (EDITOR_TAG.equals(activeTag)) {
            pdc.remove(EDITOR_ACTIVE_KEY);
        }
        player.removeMetadata("evergreen_editor_active", plugin);
    }

    public boolean isBoat(Entity entity) {
        if (entity == null || entity instanceof LivingEntity) return false;
        if (entity instanceof Vehicle) return true;
        String name = entity.getType().name();
        return name.contains("BOAT") || name.contains("RAFT") || name.contains("MINECART");
    }

    public boolean isEditableEntityType(Entity target) {
        if (target == null) return false;
        return target instanceof LivingEntity || isBoat(target);
    }

    // Centralized Blacklist for Commands and Tools
    public boolean isBlacklisted(Entity target) {
        if (target == null) return false;
        if (target instanceof Player
                || target instanceof EnderDragon
                || target instanceof Wither
                || target instanceof Giant
                || target instanceof Warden
                || target instanceof ElderGuardian) {
            return true;
        }
        if (target.hasMetadata("NPC")) {
            return true;
        }
        if (target.getPersistentDataContainer().has(GRAVE_ENTITY_KEY, PersistentDataType.BYTE)) {
            return true;
        }
        if (target instanceof ArmorStand stand && stand.isMarker()) {
            return true;
        }
        for (String tag : target.getScoreboardTags()) {
            String lower = tag.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("cushion") || lower.contains("seat") || lower.contains("gsit")) {
                return true;
            }
        }
        return false;
    }

    public String getEditError(Player player, Location loc) {
        if (Bukkit.getPluginManager().getPlugin("GriefPrevention") == null) return null;

        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(loc, false, null);

        if (claim == null) {
            return "actionbar.not_in_claim";
        }

        if (claim.allowBuild(player, Material.ARMOR_STAND) != null) {
            return "actionbar.claim_denied";
        }

        return null;
    }

    public String getAccessError(Player player, Location loc) {
        return getAccessError(player, loc, null);
    }

    public String getAccessError(Player player, Location loc, org.bukkit.event.Event triggeringEvent) {
        if (Bukkit.getPluginManager().getPlugin("GriefPrevention") == null) return null;

        me.ryanhamshire.GriefPrevention.PlayerData playerData =
                GriefPrevention.instance.dataStore.getPlayerData(player.getUniqueId());
        if (playerData != null && playerData.ignoreClaims) return null;

        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(loc, false, null);
        if (claim == null) return null;

        if (triggeringEvent != null) {
            // Pass triggeringEvent through GP's ClaimPermissionCheckEvent so GPFlags (e.g. AllowVillagerTrading) are respected
            if (claim.checkPermission(player, me.ryanhamshire.GriefPrevention.ClaimPermission.Inventory, triggeringEvent) != null) {
                return "actionbar.claim_denied";
            }
            return null;
        }

        if (claim.allowAccess(player) != null) {
            return "actionbar.claim_denied";
        }
        return null;
    }

    public boolean enterEditorMode(Player player, Entity initialTarget) {
        if (player == null || !player.isOnline() || player.isDead()) {
            return false;
        }

        if (isInOtherEditor(player)) {
            player.sendMessage(ColorUtil.parse("<red>You are already in another editor mode. Exit it before using /ee!"));
            return false;
        }

        // Force close inventory to ensure cursor items are returned to bags before saving snapshot
        player.closeInventory();

        UUID uuid = player.getUniqueId();

        if (!savedInventories.containsKey(uuid)) {
            savedInventories.put(uuid, player.getInventory().getContents());
            player.getInventory().clear();
        }

        player.getPersistentDataContainer().set(EDITOR_ACTIVE_KEY, PersistentDataType.STRING, EDITOR_TAG);
        player.setMetadata("evergreen_editor_active", new FixedMetadataValue(plugin, EDITOR_TAG));

        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1.0f, 1.5f);
        setSelection(player, initialTarget, true);
        return true;
    }

    public void exitEditorMode(Player player) {
        UUID uuid = player.getUniqueId();

        if (!savedInventories.containsKey(uuid)) {
            clearStaleEditorLock(player);
            return;
        }

        player.getInventory().clear();
        player.getInventory().setContents(savedInventories.get(uuid));

        savedInventories.remove(uuid);
        activeSelections.remove(uuid);
        currentStates.remove(uuid);
        activeAxes.remove(uuid);

        PersistentDataContainer pdc = player.getPersistentDataContainer();
        if (EDITOR_TAG.equals(pdc.get(EDITOR_ACTIVE_KEY, PersistentDataType.STRING))) {
            pdc.remove(EDITOR_ACTIVE_KEY);
        }
        player.removeMetadata("evergreen_editor_active", plugin);

        stopSparkles(uuid);

        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 1.0f, 1.5f);
        player.sendMessage(lang.getMessage("messages.exited_editor"));
    }

    public void setSelection(Player player, Entity target, boolean isInitial) {
        UUID uuid = player.getUniqueId();
        activeSelections.put(uuid, target);

        stopSparkles(uuid);

        if (target != null) {
            player.sendActionBar(lang.getMessage("actionbar.selected", "%entity%", target.getType().name()));

            // Run on main thread (Bukkit entity/world/particle APIs are not thread-safe)
            BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                if (player.isOnline() && isInEditorMode(player) && target.isValid() && target.getWorld().equals(player.getWorld())) {
                    double yOffset = target instanceof ArmorStand ? 1.8 : target.getHeight();
                    player.spawnParticle(Particle.HAPPY_VILLAGER,
                            target.getLocation().add(0, yOffset + 0.2, 0),
                            4, 0.3, 0.1, 0.3, 0.0);
                } else {
                    stopSparkles(uuid);
                }
            }, 0L, 10L);

            particleTasks.put(uuid, task);

            EditorState newState = (target instanceof ArmorStand) ? EditorState.ARMOR_STAND_PAGE_1 : EditorState.MOB_PAGE_1;
            changeState(player, newState);
        } else {
            if (isInitial) {
                player.sendMessage(lang.getMessage("messages.no_selection"));
            } else {
                player.sendActionBar(lang.getMessage("actionbar.selection_cleared"));
            }
            changeState(player, EditorState.EMPTY_PAGE);
        }
    }

    public void changeState(Player player, EditorState newState) {
        currentStates.put(player.getUniqueId(), newState);
        hotbarManager.renderHotbar(player, newState, getSelection(player), this);
    }

    public boolean hasSurvivalItem(Player player, Material material) {
        ItemStack[] inv = savedInventories.get(player.getUniqueId());
        if (inv == null) return false;
        for (ItemStack item : inv) {
            if (item != null && item.getType() == material) return true;
        }
        return false;
    }

    public void consumeSurvivalItem(Player player, Material material) {
        ItemStack[] inv = savedInventories.get(player.getUniqueId());
        if (inv == null) return;

        for (int i = 0; i < inv.length; i++) {
            ItemStack item = inv[i];
            if (item != null && item.getType() == material) {
                item.setAmount(item.getAmount() - 1);
                if (item.getAmount() <= 0) {
                    inv[i] = null;
                }
                return;
            }
        }
    }

    public Axis getActiveAxis(Player player) {
        return activeAxes.getOrDefault(player.getUniqueId(), Axis.X);
    }

    public void cycleAxis(Player player) {
        Axis current = getActiveAxis(player);
        Axis next = current == Axis.X ? Axis.Y : (current == Axis.Y ? Axis.Z : Axis.X);
        activeAxes.put(player.getUniqueId(), next);
    }

    private void stopSparkles(UUID uuid) {
        if (particleTasks.containsKey(uuid)) {
            particleTasks.get(uuid).cancel();
            particleTasks.remove(uuid);
        }
    }

    public void shutdownRestore() {
        for (UUID uuid : new HashMap<>(savedInventories).keySet()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) exitEditorMode(player);
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            clearStaleEditorLock(online);
        }
    }

    public boolean hasActiveEditors() {
        return !savedInventories.isEmpty();
    }

    public boolean isInEditorMode(Player player) {
        return savedInventories.containsKey(player.getUniqueId());
    }

    public Entity getSelection(Player player) {
        return activeSelections.get(player.getUniqueId());
    }

    public EditorState getState(Player player) {
        return currentStates.get(player.getUniqueId());
    }
}