package ever.green.commands;

import ever.green.EntityEditor;
import ever.green.managers.EditorSessionManager;
import ever.green.utils.ColorUtil;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class EditorCommand implements CommandExecutor, TabCompleter {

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

        if (player.isDead()) {
            player.sendMessage(ColorUtil.parse("<red>You cannot use the editor while dead."));
            return true;
        }

        EditorSessionManager sessionManager = plugin.getSessionManager();

        if (args.length >= 1) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("list") || sub.equals("ls") || sub.equals("pick") || sub.equals("gui")) {
                int radius = 12;
                if (args.length >= 2) {
                    try {
                        radius = Integer.parseInt(args[1]);
                    } catch (NumberFormatException e) {
                        player.sendMessage(ColorUtil.parse("<red>Please enter a valid radius (1-15). Usage: <white>/ee list [radius]"));
                        return true;
                    }
                }
                plugin.getPickerGui().open(player, radius);
                return true;
            }
        }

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

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            if ("list".startsWith(prefix)) {
                return List.of("list");
            }
            return Collections.emptyList();
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("list") || sub.equals("ls") || sub.equals("pick") || sub.equals("gui")) {
                String prefix = args[1].toLowerCase(Locale.ROOT);
                return List.of("5", "10", "15").stream().filter(s -> s.startsWith(prefix)).toList();
            }
        }
        return Collections.emptyList();
    }
}
