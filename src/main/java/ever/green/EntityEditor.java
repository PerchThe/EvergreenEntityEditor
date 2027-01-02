package ever.green;

import ever.green.commands.EditorCommand;
import ever.green.hooks.EntityEditorExpansion;
import ever.green.listeners.InteractionListener;
import ever.green.listeners.ProtectionListener;
import ever.green.managers.EditorSessionManager;
import ever.green.managers.EntityPickerGUI;
import ever.green.managers.GUIManager;
import ever.green.managers.HiddenNameManager;
import ever.green.managers.LanguageManager;
import ever.green.utils.ItemUtil;
import org.bukkit.plugin.java.JavaPlugin;

public final class EntityEditor extends JavaPlugin {

    private EditorSessionManager sessionManager;
    private GUIManager guiManager;
    private EntityPickerGUI pickerGui;
    private HiddenNameManager hiddenNameManager;
    private LanguageManager languageManager;
    private EntityEditorExpansion papiExpansion;

    @Override
    public void onEnable() {
        ItemUtil.init(this);

        // Load configurations
        this.languageManager = new LanguageManager(this);

        // Initialize managers
        this.sessionManager = new EditorSessionManager(this);
        this.guiManager = new GUIManager(this);
        this.pickerGui = new EntityPickerGUI(this);
        this.hiddenNameManager = new HiddenNameManager(this);

        if (getCommand("ee") != null) {
            EditorCommand editorCommand = new EditorCommand(this);
            getCommand("ee").setExecutor(editorCommand);
            getCommand("ee").setTabCompleter(editorCommand);
        }

        // Register all listeners!
        getServer().getPluginManager().registerEvents(new InteractionListener(this), this);
        ProtectionListener protectionListener = new ProtectionListener(this);
        getServer().getPluginManager().registerEvents(protectionListener, this);
        protectionListener.registerEntityBreakProtection(this);
        getServer().getPluginManager().registerEvents(guiManager, this);
        getServer().getPluginManager().registerEvents(pickerGui, this);
        getServer().getPluginManager().registerEvents(hiddenNameManager, this);
        hiddenNameManager.start();

        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            this.papiExpansion = new EntityEditorExpansion(this);
            this.papiExpansion.register();
        }

        getLogger().info("EvergreenEntityEditor enabled successfully.");
    }

    @Override
    public void onDisable() {
        if (papiExpansion != null) {
            papiExpansion.unregister();
            papiExpansion = null;
        }
        if (hiddenNameManager != null) hiddenNameManager.shutdown();
        if (guiManager != null) guiManager.closeAllAndRestore();
        if (sessionManager != null) sessionManager.shutdownRestore();
        getLogger().info("EvergreenEntityEditor disabled.");
    }

    public EditorSessionManager getSessionManager() { return sessionManager; }
    public GUIManager getGuiManager() { return guiManager; }
    public EntityPickerGUI getPickerGui() { return pickerGui; }
    public HiddenNameManager getHiddenNameManager() { return hiddenNameManager; }
    public LanguageManager getLang() { return languageManager; }
}