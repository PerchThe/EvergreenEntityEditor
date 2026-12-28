package ever.green.managers;

import ever.green.EntityEditor;
import ever.green.utils.ColorUtil;
import ever.green.utils.ItemUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

public class EntityPickerGUI implements Listener {

    private static final int PAGE_SIZE = 45;
    private static final int DEFAULT_RADIUS = 12;
    private static final int MAX_RADIUS = 15; // matches InteractionListener edit range (225 sq)

    private final EntityEditor plugin;
    private final NamespacedKey entityUuidKey;
    private final Map<UUID, PickerSession> openPickers = new HashMap<>();

    private record PickerSession(Inventory inventory, List<UUID> entities, int page, int radius) {}

    public EntityPickerGUI(EntityEditor plugin) {
        this.plugin = plugin;
        this.entityUuidKey = new NamespacedKey(plugin, "picker_entity_uuid");
    }

    public void open(Player player, int requestedRadius) {
        if (player == null || !player.isOnline() || player.isDead()) return;

        EditorSessionManager sessionManager = plugin.getSessionManager();
        if (sessionManager.isInOtherEditor(player)) {
            player.sendMessage(ColorUtil.parse("<red>You are already in another editor mode. Exit it before using /ee!"));
            return;
        }

        int radius = Math.max(1, Math.min(MAX_RADIUS, requestedRadius <= 0 ? DEFAULT_RADIUS : requestedRadius));
        List<Entity> nearby = findNearbyEditable(player, radius);

        if (nearby.isEmpty()) {
            player.sendActionBar(ColorUtil.parse("<dark_gray>» <red>No editable entities found within <white>" + radius + " <red>blocks in trusted claims."));
            return;
        }

        List<UUID> uuids = new ArrayList<>(nearby.size());
        for (Entity e : nearby) {
            uuids.add(e.getUniqueId());
        }

        renderPage(player, uuids, 0, radius);
    }

    private List<Entity> findNearbyEditable(Player player, int radius) {
        EditorSessionManager sessionManager = plugin.getSessionManager();
        Location playerLoc = player.getLocation();
        double maxDistSq = (double) radius * radius;
        List<Entity> list = new ArrayList<>();

        for (Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (entity == null || !entity.isValid() || entity.isDead()) continue;
            if (!sessionManager.isEditableEntityType(entity)) continue;
            if (sessionManager.isBlacklisted(entity)) continue;
            if (!entity.getPassengers().isEmpty()) continue;
            if (entity.getLocation().distanceSquared(playerLoc) > maxDistSq) continue;
            if (sessionManager.getEditError(player, entity.getLocation()) != null) continue;
            list.add(entity);
        }

        list.sort(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(playerLoc)));
        return list;
    }

    private void renderPage(Player player, List<UUID> uuids, int page, int radius) {
        int totalPages = Math.max(1, (int) Math.ceil(uuids.size() / (double) PAGE_SIZE));
        int safePage = Math.max(0, Math.min(page, totalPages - 1));

        Component title = ColorUtil.parse("      <dark_gray>• <#48ab76>Nearby Entities <dark_gray>(" + (safePage + 1) + "/" + totalPages + ") •");
        Inventory inv = Bukkit.createInventory(null, 54, title);

        Entity currentSel = plugin.getSessionManager().getSelection(player);
        Location playerLoc = player.getLocation();

        int start = safePage * PAGE_SIZE;
        int end = Math.min(start + PAGE_SIZE, uuids.size());
        int slot = 0;

        for (int i = start; i < end; i++) {
            Entity entity = Bukkit.getEntity(uuids.get(i));
            if (entity == null || !entity.isValid() || entity.isDead()) continue;
            inv.setItem(slot++, buildEntityItem(entity, playerLoc, currentSel != null && currentSel.getUniqueId().equals(entity.getUniqueId())));
        }

        ItemStack filler = ItemUtil.craftFiller();
        for (int i = 45; i < 54; i++) {
            inv.setItem(i, filler);
        }

        if (safePage > 0) {
            inv.setItem(45, ItemUtil.createEditorItem(
                    Material.ARROW, 1,
                    ColorUtil.parse("<#48ab76>« Previous Page"),
                    "picker_prev",
                    List.of(ColorUtil.parse("<gray>Go to page " + safePage))
            ));
        }

        inv.setItem(48, ItemUtil.createEditorItem(
                Material.COMPASS, 1,
                ColorUtil.parse("<#48ab76>Refresh List"),
                "picker_refresh",
                List.of(
                        ColorUtil.parse("<gray>Showing editable entities within <white>" + radius + "m"),
                        ColorUtil.parse("<#7db597>Click <white>to rescan nearby entities")
                )
        ));

        inv.setItem(50, ItemUtil.createEditorItem(
                Material.BARRIER, 1,
                ColorUtil.parse("<red>Close"),
                "picker_close",
                List.of(ColorUtil.parse("<gray>Close the entity picker"))
        ));

        if (safePage < totalPages - 1) {
            inv.setItem(53, ItemUtil.createEditorItem(
                    Material.ARROW, 1,
                    ColorUtil.parse("<#48ab76>Next Page »"),
                    "picker_next",
                    List.of(ColorUtil.parse("<gray>Go to page " + (safePage + 2)))
            ));
        }

        openPickers.put(player.getUniqueId(), new PickerSession(inv, uuids, safePage, radius));
        player.openInventory(inv);
    }

    private ItemStack buildEntityItem(Entity entity, Location playerLoc, boolean isSelected) {
        Material icon = resolveIcon(entity);
        String typeLabel = formatTypeName(entity.getType());

        Component customName = entity.customName();
        String plainCustom = customName != null ? PlainTextComponentSerializer.plainText().serialize(customName).trim() : "";

        Component displayName = !plainCustom.isEmpty()
                ? ColorUtil.parse("<#48ab76>" + plainCustom + " <dark_gray>(" + typeLabel + ")")
                : ColorUtil.parse("<#48ab76>" + typeLabel);

        double dist = entity.getWorld().equals(playerLoc.getWorld()) ? entity.getLocation().distance(playerLoc) : 0.0;
        Location loc = entity.getLocation();

        List<Component> lore = new ArrayList<>();
        lore.add(Component.empty());
        lore.add(ColorUtil.parse("<dark_gray>• <white>Distance: <#7db597>" + String.format(Locale.US, "%.1f", dist) + " blocks"));
        lore.add(ColorUtil.parse("<dark_gray>• <white>Location: <gray>" + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ()));

        List<String> tags = new ArrayList<>();
        if (entity instanceof LivingEntity living && !(entity instanceof ArmorStand) && !living.hasAI()) {
            tags.add("Frozen");
        }
        if (entity instanceof ArmorStand stand && !stand.isVisible()) {
            tags.add("Invisible");
        }
        if (entity instanceof Ageable ageable && !ageable.isAdult()) {
            tags.add("Baby");
        }
        if (entity.isGlowing()) {
            tags.add("Glowing");
        }
        if (!tags.isEmpty()) {
            lore.add(ColorUtil.parse("<dark_gray>• <white>Status: <gray>" + String.join(", ", tags)));
        }

        lore.add(Component.empty());
        if (isSelected) {
            lore.add(ColorUtil.parse("<#48ab76>✔ Currently selected"));
        } else {
            lore.add(ColorUtil.parse("<#7db597>Click <white>to select in /ee"));
        }

        ItemStack stack = new ItemStack(icon);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(displayName);
            meta.lore(lore);
            meta.getPersistentDataContainer().set(entityUuidKey, PersistentDataType.STRING, entity.getUniqueId().toString());
            if (isSelected) {
                meta.setEnchantmentGlintOverride(true);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private Material resolveIcon(Entity entity) {
        if (entity instanceof ArmorStand) return Material.ARMOR_STAND;
        String typeName = entity.getType().name();
        if (typeName.contains("MINECART")) return Material.MINECART;
        if (typeName.contains("BOAT") || typeName.contains("RAFT")) return Material.OAK_BOAT;
        Material spawnEgg = Material.matchMaterial(typeName + "_SPAWN_EGG");
        if (spawnEgg != null && spawnEgg.isItem()) return spawnEgg;
        return Material.NAME_TAG;
    }

    private String formatTypeName(EntityType type) {
        String raw = type.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        StringBuilder sb = new StringBuilder(raw.length());
        boolean cap = true;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ' ') {
                sb.append(c);
                cap = true;
            } else {
                sb.append(cap ? Character.toUpperCase(c) : c);
                cap = false;
            }
        }
        return sb.toString();
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        PickerSession session = openPickers.get(player.getUniqueId());
        if (session == null || event.getView().getTopInventory() != session.inventory()) return;

        event.setCancelled(true);

        if (event.getClickedInventory() != session.inventory()) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;

        int slot = event.getSlot();
        if (slot == 45 && session.page() > 0) {
            renderPage(player, session.entities(), session.page() - 1, session.radius());
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
            return;
        }
        if (slot == 53) {
            int totalPages = Math.max(1, (int) Math.ceil(session.entities().size() / (double) PAGE_SIZE));
            if (session.page() < totalPages - 1) {
                renderPage(player, session.entities(), session.page() + 1, session.radius());
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
            }
            return;
        }
        if (slot == 48) {
            open(player, session.radius());
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.4f);
            return;
        }
        if (slot == 50) {
            player.closeInventory();
            return;
        }

        String uuidStr = clicked.getItemMeta().getPersistentDataContainer().get(entityUuidKey, PersistentDataType.STRING);
        if (uuidStr == null) return;

        UUID entityId;
        try {
            entityId = UUID.fromString(uuidStr);
        } catch (IllegalArgumentException ignored) {
            return;
        }

        Entity target = Bukkit.getEntity(entityId);
        EditorSessionManager sessionManager = plugin.getSessionManager();

        if (target == null || !target.isValid() || target.isDead()) {
            player.sendActionBar(ColorUtil.parse("<red>That entity no longer exists."));
            open(player, session.radius());
            return;
        }
        if (!target.getWorld().equals(player.getWorld()) || target.getLocation().distanceSquared(player.getLocation()) > 225) {
            player.sendActionBar(ColorUtil.parse("<red>That entity is too far away to edit!"));
            player.closeInventory();
            return;
        }
        if (sessionManager.isBlacklisted(target)) {
            player.sendActionBar(plugin.getLang().getMessage("actionbar.blacklisted"));
            player.closeInventory();
            return;
        }
        if (!target.getPassengers().isEmpty()) {
            player.sendActionBar(ColorUtil.parse("<red>Cannot select an entity while someone is riding it!"));
            player.closeInventory();
            return;
        }
        String editError = sessionManager.getEditError(player, target.getLocation());
        if (editError != null) {
            player.sendActionBar(plugin.getLang().getMessage(editError));
            player.closeInventory();
            return;
        }

        openPickers.remove(player.getUniqueId());
        player.closeInventory();

        if (sessionManager.isInEditorMode(player)) {
            sessionManager.setSelection(player, target, false);
        } else {
            sessionManager.enterEditorMode(player, target);
        }
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        PickerSession session = openPickers.get(player.getUniqueId());
        if (session != null && event.getView().getTopInventory() == session.inventory()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        PickerSession session = openPickers.get(player.getUniqueId());
        if (session != null && event.getInventory() == session.inventory()) {
            openPickers.remove(player.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        openPickers.remove(event.getPlayer().getUniqueId());
    }
}
