package dev.lone.pocketmobs;

import dev.lone.pocketmobs.commands.MainCommand;
import dev.lone.pocketmobs.storage.MobStore;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

public final class Main extends JavaPlugin
{
    public static Main inst;
    public static volatile Object economy;
    /** @deprecated Use settings().balls so reads share one configuration snapshot. */
    @Deprecated
    public volatile BallsManager ballsManager;
    private volatile Settings settings;
    private MainCommand mainCommand;
    private BallsEventsListener eventsListener;
    private MobStore mobStore;

    public MobStore mobStore()
    {
        return mobStore;
    }

    public Settings settings()
    {
        return settings;
    }

    @Override
    public void onEnable()
    {
        inst = this;
        mobStore = new MobStore(getDataFolder().toPath().resolve("mobs"));
        try
        {
            reloadSettings();
            mainCommand = new MainCommand(this);
            eventsListener = new BallsEventsListener();
            getServer().getPluginManager().registerEvents(eventsListener, this);
        }
        catch (RuntimeException ex)
        {
            getLogger().log(Level.SEVERE, "PocketMobs failed to start", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        if (economy == null) getLogger().info(settings.lang.getStripped("vault-not-found"));
        getLogger().info(settings.lang.getStripped("plugin-enabled"));
    }

    public void reloadSettings()
    {
        setupEconomy();
        Settings next = new Settings(this);
        Settings previous = settings;
        if (previous != null) previous.balls.cleanup();
        try
        {
            next.balls.activate();
            settings = next;
            ballsManager = next.balls;
        }
        catch (RuntimeException ex)
        {
            next.balls.cleanup();
            if (previous != null) previous.balls.activate();
            throw ex;
        }
        getLogger().info("Loaded " + next.balls.balls.size() + " balls.");
    }

    @Override
    public void onDisable()
    {
        if (eventsListener != null) eventsListener.cleanupAll();
        if (mainCommand != null) mainCommand.cleanup();
        if (settings != null)
        {
            settings.balls.cleanup();
            getLogger().info(settings.lang.getStripped("plugin-disabled"));
        }
        ballsManager = null;
        economy = null;
        inst = null;
    }

    private void setupEconomy()
    {
        try
        {
            Class<?> economyClass = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> registration = getServer().getServicesManager().getRegistration(economyClass);
            economy = registration == null ? null : registration.getProvider();
        }
        catch (ClassNotFoundException ignored)
        {
            economy = null;
        }
    }
}
