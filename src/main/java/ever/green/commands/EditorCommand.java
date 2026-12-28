package ever.green.commands;

import ever.green.EntityEditor;
import ever.green.managers.EditorSessionManager;
import ever.green.utils.ColorUtil;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public class EditorCommand implements CommandExecutor {

    private final EntityEditor plugin;

    public EditorCommand(EntityEditor plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command is for players only.");
            return true;
        }

        // FIX: Prevent players from entering editor mode while dead
        if (player.isDead()) {
            player.sendMessage(ColorUtil.parse("<red>You cannot use the editor while dead."));
            return true;
        }

        EditorSessionManager sessionManager = plugin.getSessionManager();

        if (sessionManager.isInEditorMode(player)) {
            sessionManager.exitEditorMode(player);
            return true;
        }

        if (sessionManager.isInOtherEditor(player)) {
            player.sendMessage(ColorUtil.parse("<red>You are already in another editor mode. Exit it before using /ee!"));
            return true;
        }

        Entity target = player.getTargetEntity(10);

        // Enforce the exact same entity-type, blacklist, passenger, and GP claim filters as right-click selection
        if (target != null) {
            if (!sessionManager.isEditableEntityType(target)) {
                target = null;
            } else if (sessionManager.isBlacklisted(target)) {
                player.sendActionBar(plugin.getLang().getMessage("actionbar.blacklisted"));
                target = null;
            } else if (!target.getPassengers().isEmpty()) {
                player.sendActionBar(ColorUtil.parse("<red>Cannot select an entity while someone is riding it!"));
                target = null;
            } else {
                String editError = sessionManager.getEditError(player, target.getLocation());
                if (editError != null) {
                    player.sendActionBar(plugin.getLang().getMessage(editError));
                    target = null;
                }
            }
        }

        sessionManager.enterEditorMode(player, target);
        return true;
    }
}