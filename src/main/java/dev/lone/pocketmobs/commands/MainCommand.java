package dev.lone.pocketmobs.commands;

import dev.lone.pocketmobs.Constants;
import dev.lone.pocketmobs.Main;
import dev.lone.pocketmobs.Settings;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class MainCommand implements CommandExecutor, TabCompleter
{
    private static final List<String> AMOUNTS = List.of("1", "5", "15", "16", "32", "64");
    private static final List<String> SUBCOMMANDS = List.of("get", "give", "debug", "recipes", "reload");
    private final GetCmd get = new GetCmd();
    private final GiveCmd give = new GiveCmd();
    private final DebugCmd debug = new DebugCmd();
    private final RecipeCmd recipes = new RecipeCmd();
    private final ReloadCmd reload = new ReloadCmd();
    private final PluginCommand command;

    public MainCommand(Main plugin)
    {
        command = Objects.requireNonNull(plugin.getCommand("pocketmob"), "Missing command in plugin.yml");
        command.setExecutor(this);
        command.setTabCompleter(this);
    }

    public void cleanup()
    {
        recipes.cleanup();
        command.setExecutor(null);
        command.setTabCompleter(null);
    }

    private List<String> available(CommandSender sender, String partial)
    {
        return SUBCOMMANDS.stream().filter(sub -> sub.startsWith(partial))
                .filter(sub -> sender.hasPermission(sub.equals("recipes")
                        ? Constants.Permissions.USER_RECIPES : "pocketmob.admin." + sub)).toList();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args)
    {
        return switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT))
        {
            case "get" -> get.handle(sender, cmd, label, args);
            case "give" -> give.handle(sender, cmd, label, args);
            case "debug" -> debug.handle(sender, cmd, label, args);
            case "recipes" -> recipes.handle(sender, cmd, label, args);
            case "reload" -> reload.handle(sender, cmd, label, args);
            default -> {
                List<String> commands = available(sender, "");
                if (commands.isEmpty()) CommandUtils.denied(sender, "pocketmob");
                else CommandUtils.usage(sender, "/pocketmob <" + String.join("|", commands) + ">");
                yield true;
            }
        };
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String alias,
                                      @NotNull String[] args)
    {
        String partial = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        if (args.length <= 1) return available(sender, partial);

        boolean give = args[0].equalsIgnoreCase("give") && sender.hasPermission(Constants.Permissions.ADMIN_GIVE);
        if (!give && !(args[0].equalsIgnoreCase("get") && sender.hasPermission(Constants.Permissions.ADMIN_GET)))
            return List.of();
        if (give && args.length == 2)
            return Bukkit.getOnlinePlayers().stream()
                    .filter(p -> !(sender instanceof Player viewer) || viewer.canSee(p))
                    .map(Player::getName).filter(name -> name.toLowerCase(Locale.ROOT).startsWith(partial)).toList();
        int index = give ? 3 : 2;
        if (args.length == index) return Settings.get().balls.getKeys(partial);
        if (args.length == index + 1) return AMOUNTS.stream().filter(n -> n.startsWith(partial)).toList();
        return List.of();
    }
}
