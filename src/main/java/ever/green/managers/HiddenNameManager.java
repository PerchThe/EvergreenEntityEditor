package ever.green.managers;

import ever.green.EntityEditor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Hides entity nametags completely (even when looking directly at the entity) via a dedicated
 * scoreboard team with NameTagVisibility.NEVER while preserving the entity's real CustomName
 * (so Easter-egg effects like Dinnerbone, Grumm, jeb_, and Toast keep working!).
 *
 * Syncs across both the main scoreboard and per-player scoreboards (e.g. EvergreenScoreboard),
 * persists on entities via PDC, and automatically cleans up unloaded/removed entities.
 */
public class HiddenNameManager implements Listener {

    public static final String TEAM_NAME = "ee_hidename";

    private final EntityEditor plugin;
    private final NamespacedKey hiddenNameKey;
    private final Set<String> hiddenEntries = new HashSet<>();
    private BukkitTask syncTask;

    public HiddenNameManager(EntityEditor plugin) {
        this.plugin = plugin;
        this.hiddenNameKey = new NamespacedKey(plugin, "hide_name");
    }

    public void start() {
        // Scan already-loaded entities across all worlds (covers server boot & PlugMan reloads)
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (isNameHidden(entity)) {
                    entity.setCustomNameVisible(false);
                    hiddenEntries.add(entity.getUniqueId().toString());
                }
            }
        }
        syncAllScoreboards();

        // Lightweight periodic check ensures players whose scoreboard is recreated (e.g. /sb toggle)
        // receive the hidden-name team automatically. No-op when no loaded entities have hidden names.
        this.syncTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!hiddenEntries.isEmpty()) {
                syncAllScoreboards();
            }
        }, 40L, 40L);
    }

    public void shutdown() {
        if (syncTask != null) {
            syncTask.cancel();
            syncTask = null;
        }
        hiddenEntries.clear();
    }

    public boolean isNameHidden(Entity entity) {
        if (entity == null) return false;
        return entity.getPersistentDataContainer().getOrDefault(
                hiddenNameKey, PersistentDataType.BYTE, (byte) 0) == 1;
    }

    public void setNameHidden(Entity entity, boolean hidden) {
        if (entity == null) return;
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        String entry = entity.getUniqueId().toString();

        if (hidden) {
            pdc.set(hiddenNameKey, PersistentDataType.BYTE, (byte) 1);
            entity.setCustomNameVisible(false);
            hiddenEntries.add(entry);
            addEntryToAllScoreboards(entry);
        } else {
            pdc.remove(hiddenNameKey);
            hiddenEntries.remove(entry);
            removeEntryFromAllScoreboards(entry);
            // Restore default visibility behavior when un-hiding a named entity
            if (entity.customName() != null) {
                entity.setCustomNameVisible(entity instanceof ArmorStand);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        boolean addedAny = false;
        for (Entity entity : event.getEntities()) {
            if (isNameHidden(entity)) {
                entity.setCustomNameVisible(false);
                if (hiddenEntries.add(entity.getUniqueId().toString())) {
                    addEntryToAllScoreboards(entity.getUniqueId().toString());
                    addedAny = true;
                }
            }
        }
        if (addedAny) {
            syncAllScoreboards();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityRemove(EntityRemoveEvent event) {
        String entry = event.getEntity().getUniqueId().toString();
        if (hiddenEntries.remove(entry)) {
            removeEntryFromAllScoreboards(entry);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (hiddenEntries.isEmpty()) return;
        Player player = event.getPlayer();
        // Sync both immediately and 20 ticks later after per-player scoreboards attach
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && !hiddenEntries.isEmpty()) {
                syncScoreboard(player.getScoreboard());
            }
        }, 1L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && !hiddenEntries.isEmpty()) {
                syncScoreboard(player.getScoreboard());
            }
        }, 25L);
    }

    private Set<Scoreboard> collectActiveScoreboards() {
        Set<Scoreboard> boards = Collections.newSetFromMap(new IdentityHashMap<>());
        ScoreboardManager mgr = Bukkit.getScoreboardManager();
        if (mgr != null) {
            boards.add(mgr.getMainScoreboard());
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            Scoreboard sb = p.getScoreboard();
            if (sb != null) boards.add(sb);
        }
        return boards;
    }

    private Team getOrCreateTeam(Scoreboard sb) {
        Team team = sb.getTeam(TEAM_NAME);
        if (team == null) {
            team = sb.registerNewTeam(TEAM_NAME);
            team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        } else if (team.getOption(Team.Option.NAME_TAG_VISIBILITY) != Team.OptionStatus.NEVER) {
            team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        }
        return team;
    }

    private void syncAllScoreboards() {
        for (Scoreboard sb : collectActiveScoreboards()) {
            syncScoreboard(sb);
        }
    }

    private void syncScoreboard(Scoreboard sb) {
        if (sb == null) return;
        Team team = sb.getTeam(TEAM_NAME);
        if (hiddenEntries.isEmpty()) {
            if (team != null) {
                for (String existing : Set.copyOf(team.getEntries())) {
                    team.removeEntry(existing);
                }
            }
            return;
        }
        team = getOrCreateTeam(sb);
        for (String existing : Set.copyOf(team.getEntries())) {
            if (!hiddenEntries.contains(existing)) {
                team.removeEntry(existing);
            }
        }
        for (String entry : hiddenEntries) {
            if (!team.hasEntry(entry)) {
                team.addEntry(entry);
            }
        }
    }

    private void addEntryToAllScoreboards(String entry) {
        for (Scoreboard sb : collectActiveScoreboards()) {
            Team team = getOrCreateTeam(sb);
            if (!team.hasEntry(entry)) {
                team.addEntry(entry);
            }
        }
    }

    private void removeEntryFromAllScoreboards(String entry) {
        for (Scoreboard sb : collectActiveScoreboards()) {
            Team team = sb.getTeam(TEAM_NAME);
            if (team != null && team.hasEntry(entry)) {
                team.removeEntry(entry);
            }
        }
    }
}
