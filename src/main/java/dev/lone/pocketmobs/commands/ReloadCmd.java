package dev.lone.pocketmobs.commands;

import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Main;
import dev.lone.pocketmobs.Settings;
import dev.lone.pocketmobs.utils.Sched;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.atomic.AtomicBoolean;

public class ReloadCmd
{
    private static final AtomicBoolean RELOADING = new AtomicBoolean(false);

    public boolean handle(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args)
    {
        if (!sender.hasPermission(Constants.Permissions.ADMIN_RELOAD))
        {
            CommandUtils.denied(sender, Constants.Permissions.ADMIN_RELOAD);
            return true;
        }

        if (!RELOADING.compareAndSet(false, true))
        {
            sender.sendMessage(Settings.get().lang.component("reload-busy"));
            return true;
        }

        sender.sendMessage(Settings.get().lang.component("reload-start"));
        Sched.runGlobal(() -> {
            try
            {
                Main.inst.reloadSettings();
                sender.sendMessage(Settings.get().lang.getColored("reloaded"));
            }
            catch (Exception e)
            {
                sender.sendMessage(Settings.get().lang.component("reload-failed"));
                Main.inst.getLogger().severe("Failed to reload PocketMobs: " + e.getMessage());
            }
            finally
            {
                RELOADING.set(false);
            }
        });
        return true;
    }
}
