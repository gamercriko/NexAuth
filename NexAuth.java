package com.nexauth;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.logging.Level;

public final class NexAuth extends JavaPlugin {

    public static final String DEFAULT_TITLE = "&b&lNex&e&lAuth";

    private Database database;
    private AuthManager authManager;
    private Messages messages;
    private FloodgateHook floodgate;
    private LogFilter logFilter;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.messages = new Messages(this);
        this.floodgate = new FloodgateHook();

        String type = getConfig().getString("database.type", "sqlite");
        if (!type.equalsIgnoreCase("sqlite")) {
            getLogger().warning("Unsupported database type '" + type + "'. Using SQLite.");
        }
        this.database = new Database(new File(getDataFolder(), getConfig().getString("database.file", "nexauth.db")));
        try {
            database.init();
        } catch (Exception ex) {
            getLogger().log(Level.SEVERE, "Could not initialise the database. Disabling NexAuth.", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.authManager = new AuthManager(this);
        getServer().getPluginManager().registerEvents(new AuthListener(this), this);

        AuthCommands commands = new AuthCommands(this);
        for (String name : new String[]{"register", "login", "logout", "settittle", "authreload"}) {
            PluginCommand pc = getCommand(name);
            if (pc != null) {
                pc.setExecutor(commands);
                pc.setTabCompleter(commands);
            }
        }

        this.logFilter = LogFilter.install(this);

        for (Player p : Bukkit.getOnlinePlayers()) {
            authManager.markOnline(p);
            authManager.handleJoin(p);
        }
        getLogger().info("NexAuth v" + getPluginMeta().getVersion() + " enabled. Secure Login. Secure Play.");
    }

    @Override
    public void onDisable() {
        if (logFilter != null) logFilter.disable();
        if (authManager != null) authManager.shutdown();
        if (database != null) database.close();
    }

    public String title() {
        return getConfig().getString("title", DEFAULT_TITLE);
    }

    public void debug(String message) {
        if (getConfig().getBoolean("debug", false)) {
            getLogger().info("[debug] " + message);
        }
    }

    public Database database() { return database; }
    public AuthManager auth() { return authManager; }
    public Messages messages() { return messages; }
    public FloodgateHook floodgate() { return floodgate; }
}
