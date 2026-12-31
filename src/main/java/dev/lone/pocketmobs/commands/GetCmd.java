package dev.lone.pocketmobs.commands;

import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Settings;
import dev.lone.pocketmobs.data.Ball;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public class GetCmd
{
    public boolean handle(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args)
    {
        if (!(sender instanceof Player player))
            return true;

        if (!player.hasPermission(Constants.Permissions.ADMIN_GET))
        {
            CommandUtils.denied(player, Constants.Permissions.ADMIN_GET);
            return true;
        }

        if (args.length < 2 || args.length > 3)
        {
            CommandUtils.usage(player, "/pocketmob get <ball> [amount]");
            return true;
        }

        Ball ball = CommandUtils.findBall(player, args[1]);
        if (ball == null) return true;

        int amount = args.length == 3 ? CommandUtils.parseAmount(player, args[2]) : 1;

        String itemName = CommandUtils.giveBalls(player, ball, amount);

        player.sendMessage(Settings.get().lang.getColored("obtained")
                .replace("{amount}", String.valueOf(amount))
                .replace("{item}", itemName));
        return true;
    }
}
