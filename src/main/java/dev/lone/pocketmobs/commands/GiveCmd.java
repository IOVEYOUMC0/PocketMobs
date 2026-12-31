package dev.lone.pocketmobs.commands;

import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Settings;
import dev.lone.pocketmobs.data.Ball;
import dev.lone.pocketmobs.utils.Sched;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public class GiveCmd
{
    public boolean handle(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args)
    {
        if (!sender.hasPermission(Constants.Permissions.ADMIN_GIVE))
        {
            CommandUtils.denied(sender, Constants.Permissions.ADMIN_GIVE);
            return true;
        }

        if (args.length < 3 || args.length > 4)
        {
            CommandUtils.usage(sender, "/pocketmob give <player> <ball> [amount]");
            return true;
        }

        Ball ball = CommandUtils.findBall(sender, args[2]);
        if (ball == null) return true;

        int amount = args.length == 4 ? CommandUtils.parseAmount(sender, args[3]) : 1;

        Player playerToGive = Bukkit.getPlayerExact(args[1]);
        if (playerToGive == null)
        {
            sender.sendMessage(Settings.get().lang.getColored("offline-player"));
            return true;
        }

        String offline = Settings.get().lang.getColored("offline-player");
        Sched.runAtEntity(playerToGive, () -> {
            if (!playerToGive.isOnline())
            {
                sender.sendMessage(offline);
                return;
            }
            String itemName = CommandUtils.giveBalls(playerToGive, ball, amount);
            sender.sendMessage(Settings.get().lang.getColored("given-item")
                    .replace("{item}", itemName)
                    .replace("{player}", playerToGive.getName()));
            playerToGive.sendMessage(Settings.get().lang.getColored("obtained")
                    .replace("{amount}", String.valueOf(amount))
                    .replace("{item}", itemName));
        }, () -> sender.sendMessage(offline));
        return true;
    }
}
