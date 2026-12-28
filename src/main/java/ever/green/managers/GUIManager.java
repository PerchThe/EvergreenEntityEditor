package ever.green.managers;

import ever.green.EntityEditor;
import ever.green.utils.ColorUtil;
import ever.green.utils.EditorState;
import ever.green.utils.ItemUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class GUIManager implements Listener {

    private final EntityEditor plugin;
    private final LanguageManager lang;

    private final Map<UUID, ArmorStand> openEquipmentMenus = new HashMap<>();
    private final Map<UUID, UUID> standToEditorPlayer = new HashMap<>();
    private final Map<UUID, Inventory> openEquipmentInventories = new HashMap<>();

    private final int SLOT_HELMET = 28;
    private final int SLOT_CHEST = 29;
    private final int SLOT_LEGS = 30;
    private final int SLOT_BOOTS = 31;
    private final int SLOT_MAINHAND = 33;
    private final int SLOT_OFFHAND = 34;

    private final int[] EQUIPMENT_SLOTS = {SLOT_HELMET, SLOT_CHEST, SLOT_LEGS, SLOT_BOOTS, SLOT_MAINHAND, SLOT_OFFHAND};

    public GUIManager(EntityEditor plugin) {
        this.plugin = plugin;
        this.lang = plugin.getLang();
    }

    public boolean isStandLocked(UUID standId) {
        return standToEditorPlayer.containsKey(standId);
    }

    public void openEquipmentGUI(Player player, ArmorStand stand) {
        if (player == null || !player.isOnline() || player.isDead()) return;
        if (stand == null || !stand.isValid() || stand.isDead()) {
            player.sendMessage(ColorUtil.parse("<red>That Armor Stand no longer exists."));
            return;
        }
        if (openEquipmentMenus.containsKey(player.getUniqueId())) return;

        UUID existingEditor = standToEditorPlayer.get(stand.getUniqueId());
        if (existingEditor != null) {
            Player existingPlayer = Bukkit.getPlayer(existingEditor);
            if (existingPlayer != null && existingPlayer.isOnline() && openEquipmentMenus.containsKey(existingEditor)) {
                player.sendActionBar(ColorUtil.parse("<red>Someone is already editing this Armor Stand's equipment!"));
                return;
            }
            standToEditorPlayer.remove(stand.getUniqueId());
        }

        plugin.getSessionManager().exitEditorMode(player);

        Inventory inv = Bukkit.createInventory(null, 45, lang.getMessage("gui.equipment.title"));

        ItemStack filler = ItemUtil.craftFiller();
        for (int i = 0; i < 45; i++) {
            inv.setItem(i, filler);
        }

        inv.setItem(SLOT_HELMET - 18, buildIndicator(Material.LEATHER_HELMET, "helmet"));
        inv.setItem(SLOT_CHEST - 18, buildIndicator(Material.LEATHER_CHESTPLATE, "chestplate"));
        inv.setItem(SLOT_LEGS - 18, buildIndicator(Material.LEATHER_LEGGINGS, "leggings"));
        inv.setItem(SLOT_BOOTS - 18, buildIndicator(Material.LEATHER_BOOTS, "boots"));
        inv.setItem(SLOT_MAINHAND - 18, buildIndicator(Material.WOODEN_SWORD, "main_hand"));
        inv.setItem(SLOT_OFFHAND - 18, buildIndicator(Material.SHIELD, "off_hand"));

        // Move (clone + clear) equipment from the ArmorStand into the GUI so the GUI is the sole
        // authoritative holder while open — prevents breaking or concurrent looting dupes.
        EntityEquipment eq = stand.getEquipment();
        if (eq != null) {
            inv.setItem(SLOT_HELMET, cloneOrNull(eq.getHelmet()));
            inv.setItem(SLOT_CHEST, cloneOrNull(eq.getChestplate()));
            inv.setItem(SLOT_LEGS, cloneOrNull(eq.getLeggings()));
            inv.setItem(SLOT_BOOTS, cloneOrNull(eq.getBoots()));
            inv.setItem(SLOT_MAINHAND, cloneOrNull(eq.getItemInMainHand()));
            inv.setItem(SLOT_OFFHAND, cloneOrNull(eq.getItemInOffHand()));

            eq.setHelmet(null);
            eq.setChestplate(null);
            eq.setLeggings(null);
            eq.setBoots(null);
            eq.setItemInMainHand(null);
            eq.setItemInOffHand(null);
        }

        openEquipmentMenus.put(player.getUniqueId(), stand);
        standToEditorPlayer.put(stand.getUniqueId(), player.getUniqueId());
        openEquipmentInventories.put(player.getUniqueId(), inv);

        player.openInventory(inv);
        if (player.getOpenInventory().getTopInventory() != inv) {
            reconcileAndClose(player, inv, false);
        }
    }

    private static ItemStack cloneOrNull(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        return item.clone();
    }

    private ItemStack buildIndicator(Material mat, String key) {
        return ItemUtil.createEditorItem(mat, 1, lang.getMessage("gui.equipment." + key), "indicator", null);
    }

    private boolean isEquipmentSlot(int slot) {
        for (int eqSlot : EQUIPMENT_SLOTS) {
            if (slot == eqSlot) return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onLockedStandDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof ArmorStand stand && standToEditorPlayer.containsKey(stand.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onLockedStandManipulate(PlayerArmorStandManipulateEvent event) {
        if (standToEditorPlayer.containsKey(event.getRightClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLockedStandDeath(EntityDeathEvent event) {
        handleStandRemoved(event.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLockedStandRemove(EntityRemoveEvent event) {
        handleStandRemoved(event.getEntity().getUniqueId());
    }

    private void handleStandRemoved(UUID standId) {
        UUID editorId = standToEditorPlayer.get(standId);
        if (editorId == null) return;
        Player editor = Bukkit.getPlayer(editorId);
        Inventory inv = openEquipmentInventories.get(editorId);
        if (editor != null && inv != null) {
            reconcileAndClose(editor, inv, false);
            if (editor.isOnline() && editor.getOpenInventory().getTopInventory() == inv) {
                editor.closeInventory();
            }
        } else {
            standToEditorPlayer.remove(standId);
            openEquipmentMenus.remove(editorId);
            openEquipmentInventories.remove(editorId);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        Inventory inv = openEquipmentInventories.get(player.getUniqueId());
        if (inv != null) {
            reconcileAndClose(player, inv, false);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Inventory inv = openEquipmentInventories.get(player.getUniqueId());
        if (inv != null) {
            reconcileAndClose(player, inv, false);
            if (player.getOpenInventory().getTopInventory() == inv) {
                player.closeInventory();
            }
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory tracked = openEquipmentInventories.get(player.getUniqueId());
        if (tracked == null || event.getView().getTopInventory() != tracked) return;

        if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return;
        }

        if (event.getClickedInventory() == event.getView().getBottomInventory()) {
            if (event.isShiftClick()) {
                event.setCancelled(true);
            }
            return;
        }

        if (event.getClickedInventory() == event.getView().getTopInventory()) {
            if (!isEquipmentSlot(event.getSlot())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory tracked = openEquipmentInventories.get(player.getUniqueId());
        if (tracked == null || event.getView().getTopInventory() != tracked) return;

        for (int slot : event.getRawSlots()) {
            if (slot < 45 && !isEquipmentSlot(slot)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Inventory tracked = openEquipmentInventories.get(player.getUniqueId());
        if (tracked == null || event.getInventory() != tracked) return;

        reconcileAndClose(player, tracked, true);
    }

    private void reconcileAndClose(Player player, Inventory inv, boolean reopenEditor) {
        UUID playerId = player.getUniqueId();
        ArmorStand stand = openEquipmentMenus.remove(playerId);
        openEquipmentInventories.remove(playerId);
        if (stand == null) return;
        standToEditorPlayer.remove(stand.getUniqueId(), playerId);

        ItemStack helmet = cloneOrNull(inv.getItem(SLOT_HELMET));
        ItemStack chest = cloneOrNull(inv.getItem(SLOT_CHEST));
        ItemStack legs = cloneOrNull(inv.getItem(SLOT_LEGS));
        ItemStack boots = cloneOrNull(inv.getItem(SLOT_BOOTS));
        ItemStack mainHand = cloneOrNull(inv.getItem(SLOT_MAINHAND));
        ItemStack offHand = cloneOrNull(inv.getItem(SLOT_OFFHAND));

        // Clear the GUI equipment slots immediately so items can never be read/reconciled twice
        for (int eqSlot : EQUIPMENT_SLOTS) {
            inv.setItem(eqSlot, null);
        }

        if (!stand.isValid() || stand.isDead()) {
            ItemStack[] all = {helmet, chest, legs, boots, mainHand, offHand};
            for (ItemStack item : all) {
                if (item != null && !item.getType().isAir()) {
                    Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
                    for (ItemStack drop : leftover.values()) {
                        player.getWorld().dropItemNaturally(player.getLocation(), drop);
                    }
                }
            }
            if (player.isOnline()) {
                player.sendMessage(ColorUtil.parse("<red>The Armor Stand was destroyed! Your items were returned."));
            }
            return;
        }

        EntityEquipment eq = stand.getEquipment();
        if (eq != null) {
            eq.setHelmet(helmet);
            eq.setChestplate(chest);
            eq.setLeggings(legs);
            eq.setBoots(boots);
            eq.setItemInMainHand(mainHand);
            eq.setItemInOffHand(offHand);
        }

        if (player.isOnline()) {
            player.playSound(player.getLocation(), org.bukkit.Sound.ITEM_ARMOR_EQUIP_GENERIC, 1f, 1f);
        }

        if (reopenEditor && plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && !player.isDead() && stand.isValid() && !stand.isDead()
                        && !openEquipmentMenus.containsKey(playerId)
                        && !plugin.getSessionManager().isInOtherEditor(player)) {
                    if (plugin.getSessionManager().enterEditorMode(player, stand)) {
                        plugin.getSessionManager().changeState(player, EditorState.ARMOR_STAND_PAGE_3);
                    }
                }
            }, 1L);
        }
    }

    public void closeAllAndRestore() {
        for (UUID playerId : new ArrayList<>(openEquipmentMenus.keySet())) {
            Player player = Bukkit.getPlayer(playerId);
            Inventory inv = openEquipmentInventories.get(playerId);
            if (player != null && inv != null) {
                reconcileAndClose(player, inv, false);
                if (player.isOnline() && player.getOpenInventory().getTopInventory() == inv) {
                    player.closeInventory();
                }
            } else {
                ArmorStand stand = openEquipmentMenus.remove(playerId);
                openEquipmentInventories.remove(playerId);
                if (stand != null) {
                    standToEditorPlayer.remove(stand.getUniqueId(), playerId);
                    if (inv != null && stand.isValid() && !stand.isDead() && stand.getEquipment() != null) {
                        EntityEquipment eq = stand.getEquipment();
                        eq.setHelmet(cloneOrNull(inv.getItem(SLOT_HELMET)));
                        eq.setChestplate(cloneOrNull(inv.getItem(SLOT_CHEST)));
                        eq.setLeggings(cloneOrNull(inv.getItem(SLOT_LEGS)));
                        eq.setBoots(cloneOrNull(inv.getItem(SLOT_BOOTS)));
                        eq.setItemInMainHand(cloneOrNull(inv.getItem(SLOT_MAINHAND)));
                        eq.setItemInOffHand(cloneOrNull(inv.getItem(SLOT_OFFHAND)));
                        for (int eqSlot : EQUIPMENT_SLOTS) inv.setItem(eqSlot, null);
                    }
                }
            }
        }
    }
}