package ever.green.hooks;

import ever.green.EntityEditor;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class EntityEditorExpansion extends PlaceholderExpansion {

    private final EntityEditor plugin;

    public EntityEditorExpansion(EntityEditor plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "evergreen";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Lambrechts";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(OfflinePlayer offlinePlayer, @NotNull String params) {
        if (params.equalsIgnoreCase("entityeditor_using")) {
            if (offlinePlayer == null) return "false";
            Player online = offlinePlayer.getPlayer();
            if (online == null) return "false";
            return String.valueOf(plugin.getSessionManager().isInEditorMode(online));
        }
        return null;
    }
}
