package com.trackeditems;

import com.trackeditems.api.TrackedItemsApi;
import com.trackeditems.integration.CatalogService;
import com.trackeditems.integration.CrateRewards;
import com.trackeditems.integration.DiscordAnnouncements;
import com.trackeditems.integration.TrackedPlaceholders;
import org.bukkit.plugin.ServicePriority;
import com.trackeditems.command.TrackedItemsCommand;
import com.trackeditems.config.PluginConfig;
import com.trackeditems.data.DataManager;
import com.trackeditems.data.SqlDataManager;
import com.trackeditems.config.StorageSettings.Backend;
import com.trackeditems.gui.GuiListener;
import com.trackeditems.gui.GuiManager;
import com.trackeditems.platform.ServerPlatform;
import com.trackeditems.platform.ServerTasks;
import com.trackeditems.tracking.TrackingListener;
import com.trackeditems.tracking.TrackingManager;
import com.trackeditems.util.ItemKeys;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Main class for the TrackedItems plugin. Owns all managers and wires up the
 * command, listeners and the periodic scan task.
 */
public final class TrackedItemsPlugin extends JavaPlugin {

    private ServerPlatform platform;
    private ServerTasks tasks;
    private PluginConfig pluginConfig;
    private DataManager dataManager;
    private ItemKeys itemKeys;
    private GuiManager guiManager;
    private TrackingManager trackingManager;
    private Runnable unregisterPlaceholders;
    private DiscordAnnouncements discord;
    private CrateRewards rewards;

    public CrateRewards getRewards() { return rewards; }

    @Override
    public void onEnable() {
        this.platform = ServerPlatform.detect();
        this.tasks = platform.tasks(this);
        // Config + messages (also saves defaults from resources).
        this.pluginConfig = new PluginConfig(this);
        if (!pluginConfig.reload()) {
            throw new IllegalStateException("Could not load the TrackedItems configuration.");
        }

        // Hidden-tag keys and persistent data.
        this.itemKeys = platform.itemKeys(this);
        var storage = pluginConfig.integrations().storage();
        this.dataManager = storage.type() == Backend.YAML
                ? new DataManager(this) : new SqlDataManager(this, storage);
        this.dataManager.load();

        // Managers.
        this.guiManager = new GuiManager(this, pluginConfig, dataManager, itemKeys);
        this.trackingManager = new TrackingManager(this, pluginConfig, dataManager, itemKeys);
        trackingManager.onChange(getServer().getPluginManager()::callEvent);
        if (dataManager instanceof SqlDataManager sql) {
            sql.start(removed -> {
                if (isEnabled()) {
                    tasks.later(() -> trackingManager.cleanOnlineItems(removed));
                }
            });
        }
        var api = new CatalogService(dataManager, itemKeys, trackingManager);
        rewards = new CrateRewards(this, api);
        rewards.hookExcellentCrates();
        getServer().getServicesManager().register(TrackedItemsApi.class, api, this, ServicePriority.Normal);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            unregisterPlaceholders = TrackedPlaceholders.install(this);
        }

        // Command.
        TrackedItemsCommand command =
                new TrackedItemsCommand(this, pluginConfig, dataManager, guiManager, trackingManager, itemKeys);
        PluginCommand pluginCommand = getCommand("trackeditems");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        } else {
            getLogger().severe("Command 'trackeditems' is missing from plugin.yml!");
        }

        // Listeners.
        discord = new DiscordAnnouncements(pluginConfig, getLogger());
        getServer().getPluginManager().registerEvents(discord, this);
        getServer().getPluginManager().registerEvents(new GuiListener(pluginConfig, guiManager), this);
        getServer().getPluginManager().registerEvents(new TrackingListener(trackingManager, itemKeys), this);
        platform.registerEvents(this);

        // Periodic safety-net scan.
        trackingManager.startScanTask();

        // Live "time since" updates for open menus.
        guiManager.startRefreshTask();

        getLogger().info("TrackedItems v" + getDescription().getVersion() + " enabled on "
                + getServer().getName() + " using " + tasks.getClass().getSimpleName() + ".");
    }

    @Override
    public void onDisable() {
        if (discord != null) {
            discord.close();
        }
        if (unregisterPlaceholders != null) {
            unregisterPlaceholders.run();
            unregisterPlaceholders = null;
        }
        if (trackingManager != null) {
            trackingManager.stopScanTask();
        }
        try {
            if (guiManager != null) {
                guiManager.stopRefreshTask();
                guiManager.closeOpenMenus();
            }
        } finally {
            if (dataManager != null) {
                dataManager.close();
            }
        }
        getLogger().info("TrackedItems disabled.");
    }

    public PluginConfig getPluginConfig() {
        return pluginConfig;
    }

    public ServerTasks getTasks() {
        return tasks;
    }

    public ServerPlatform getPlatform() {
        return platform;
    }

    public DataManager getDataManager() {
        return dataManager;
    }

    public ItemKeys getItemKeys() {
        return itemKeys;
    }

    public GuiManager getGuiManager() {
        return guiManager;
    }

    public TrackingManager getTrackingManager() {
        return trackingManager;
    }
}
