package dev.lone.pocketmobs;

import dev.lone.pocketmobs.data.Ball;
import dev.lone.pocketmobs.data.BallEffect;
import dev.lone.pocketmobs.data.ParticleData;
import dev.lone.pocketmobs.data.SoundData;
import dev.lone.pocketmobs.utils.CustomConfigFile;
import dev.lone.pocketmobs.utils.HeadUtils;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A reload builds a new catalog. Region threads may finish operations on the old one. */
public final class BallsManager
{
    private static final int BALLS_CONFIG_VERSION = 2;
    private static final List<String> LORE_KEYS = List.of("lore", "filled-lore");
    private final Main plugin;
    public final List<Ball> balls;
    private final Map<String, Ball> byName;
    private final List<Permission> addedPermissions = new ArrayList<>();
    private final List<NamespacedKey> addedRecipes = new ArrayList<>();

    BallsManager(Main plugin, CustomConfigFile settings, CustomConfigFile lang)
    {
        this.plugin = plugin;
        CustomConfigFile file = new CustomConfigFile(plugin, "balls");
        ConfigurationSection section = file.getConfig().getConfigurationSection("balls");
        if (section == null)
            throw new IllegalArgumentException("Missing 'balls' section in balls.yml");
        if (file.getConfig().contains("balls-config-version") && !file.getConfig().isInt("balls-config-version"))
            throw new IllegalArgumentException("balls-config-version must be an integer.");
        int version = file.getConfig().getInt("balls-config-version", 1);
        if (version > BALLS_CONFIG_VERSION)
            throw new IllegalArgumentException("This balls.yml needs a newer PocketMobs version.");
        if (version < BALLS_CONFIG_VERSION)
            migrateLore(section, bundledBalls(plugin));

        Map<String, BallEffect> defaults = new HashMap<>();
        for (String name : List.of("catch", "free", "missed", "not_spawned"))
            defaults.put(name, effect(settings.getConfig(), "default.ball.effects." + name, null));

        Map<String, Ball> entries = new LinkedHashMap<>();
        for (String key : section.getKeys(false))
        {
            ConfigurationSection cfg = section.getConfigurationSection(key);
            if (cfg == null || key.isBlank() || key.length() > Constants.MAX_BALL_NAME_LENGTH)
                throw new IllegalArgumentException("Invalid ball definition '" + key + "' in balls.yml");
            if (cfg.contains("enabled") && !cfg.isBoolean("enabled"))
                throw new IllegalArgumentException("balls." + key + ".enabled must be true or false.");
            if (!cfg.getBoolean("enabled", true)) continue;
            validateRules(cfg);

            Ball ball = new Ball(key, HeadUtils.normalizeTextureReference(cfg.getString("head-texture")));
            String materialName = cfg.getString("item-material", "PLAYER_HEAD");
            Material material = Material.matchMaterial(materialName);
            if (material == null || !material.isItem() || material.isAir())
            {
                plugin.getLogger().warning("Invalid material '" + materialName + "' for " + key + ", using PLAYER_HEAD.");
                material = Material.PLAYER_HEAD;
            }
            ball.setItemMaterial(material);
            ball.setCustomModelData(cfg.getInt("custom-model-data", -1));
            ball.setDisplayName("§r" + CustomConfigFile.renderColors(cfg.getString("display-name", key)));
            ball.setConfiguredLore(cfg.getStringList("lore"));
            ball.setConfiguredFilledLore(cfg.getStringList("filled-lore"));
            if (settings.getBoolean("logic.buy.enabled") && Main.economy != null && cfg.getBoolean("buy.enabled"))
            {
                double price = cfg.getDouble("buy.price");
                int amount = cfg.getInt("buy.amount");
                if (Double.isFinite(price) && price > 0 && amount >= 1 && amount <= Constants.MAX_COMMAND_AMOUNT)
                {
                    ball.setBuyPrice(price);
                    ball.buyAmount = amount;
                }
                else plugin.getLogger().warning("Invalid buy.price or buy.amount for " + key + ", purchase disabled.");
            }

            cfg.getStringList("catchable-entities").forEach(ball::addCatchableEntity);
            cfg.getStringList("blacklisted-entities").forEach(ball::addBlacklistedEntity);
            ball.catchEffect = effect(cfg, "effects.catch", defaults.get("catch"));
            ball.freeEffect = effect(cfg, "effects.free", defaults.get("free"));
            ball.missedEffect = effect(cfg, "effects.missed", defaults.get("missed"));
            ball.notSpawnedEffect = effect(cfg, "effects.not_spawned", defaults.get("not_spawned"));

            ball.setUnlimitedUsages(cfg.getBoolean("unlimited-usages"));
            ball.setMaxUsages(ball.unlimitedUsages ? -1 : Math.max(1, cfg.getInt("max-usages", 1)));
            double chance = cfg.getDouble("catch-success", 100);
            ball.setCatchSuccessPercentage(chance);
            ball.initLore(lang);

            if (settings.getBoolean("logic.craft.enabled", true) && cfg.getBoolean("craft-recipe.enabled"))
                prepareRecipe(ball, cfg.getConfigurationSection("craft-recipe"));
            entries.put(key, ball);
        }
        balls = List.copyOf(entries.values());
        byName = Map.copyOf(entries);
        if (version < BALLS_CONFIG_VERSION)
        {
            file.getConfig().set("balls-config-version", BALLS_CONFIG_VERSION);
            file.save();
            plugin.getLogger().info("Migrated balls.yml from v" + version + " to v" + BALLS_CONFIG_VERSION);
        }
    }

    private static ConfigurationSection bundledBalls(Main plugin)
    {
        var stream = plugin.getResource("balls.yml");
        if (stream == null) throw new IllegalStateException("Missing bundled balls.yml");
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8))
        {
            YamlConfiguration defaults = new YamlConfiguration();
            defaults.load(reader);
            return defaults.getConfigurationSection("balls");
        }
        catch (IOException | InvalidConfigurationException e)
        {
            throw new IllegalStateException("Cannot read bundled balls.yml", e);
        }
    }

    // V2 only adds lore. Never restore removed balls, recipes or rules from the bundled file.
    static void migrateLore(ConfigurationSection balls, ConfigurationSection defaults)
    {
        for (String id : balls.getKeys(false))
        {
            ConfigurationSection target = balls.getConfigurationSection(id);
            ConfigurationSection source = defaults.getConfigurationSection(id);
            if (target == null || source == null) continue;
            for (String key : LORE_KEYS)
                if (!target.contains(key) && source.isList(key))
                    target.set(key, source.getStringList(key));
        }
    }

    static void validateRules(ConfigurationSection cfg)
    {
        for (String key : LORE_KEYS)
            if (cfg.contains(key) && (!cfg.isList(key) || cfg.getList(key, List.of()).stream()
                    .anyMatch(entry -> !(entry instanceof String))))
                throw new IllegalArgumentException(cfg.getCurrentPath() + "." + key + " must be a list of text lines.");
        for (String key : List.of("unlimited-usages", "buy.enabled", "craft-recipe.enabled"))
            if (cfg.contains(key) && !cfg.isBoolean(key))
                throw new IllegalArgumentException(cfg.getCurrentPath() + "." + key + " must be true or false.");
        for (String key : List.of("catchable-entities", "blacklisted-entities"))
            if (cfg.contains(key) && (!cfg.isList(key) || cfg.getList(key, List.of()).stream()
                    .anyMatch(entry -> !(entry instanceof String s) || s.isBlank())))
                throw new IllegalArgumentException(cfg.getCurrentPath() + "." + key + " must be a list of names.");
        if (cfg.contains("catch-success") && (!(cfg.get("catch-success") instanceof Number chance)
                || !Double.isFinite(chance.doubleValue()) || chance.doubleValue() < 0 || chance.doubleValue() > 100))
            throw new IllegalArgumentException(cfg.getCurrentPath() + ".catch-success must be between 0 and 100.");
        if (!cfg.getBoolean("unlimited-usages") && cfg.contains("max-usages")
                && (!cfg.isInt("max-usages") || cfg.getInt("max-usages") < 1))
            throw new IllegalArgumentException(cfg.getCurrentPath() + ".max-usages must be a positive integer.");
    }

    private BallEffect effect(ConfigurationSection cfg, String path, BallEffect fallback)
    {
        if (fallback != null && !cfg.isConfigurationSection(path)) return fallback;
        try
        {
            String particle = path + ".particle.";
            String sound = path + ".sound.";
            ParticleData particles = fallback != null && !cfg.contains(path + ".particle") ? fallback.particleData()
                    : new ParticleData(cfg.getString(particle + "name", "FLAME"), cfg.getInt(particle + "amount", 10),
                            cfg.getString(particle + "color"));
            SoundData audio = fallback != null && !cfg.contains(path + ".sound") ? fallback.soundData()
                    : new SoundData(cfg.getString(sound + "name", "ENTITY_EXPERIENCE_ORB_PICKUP"),
                            (float) cfg.getDouble(sound + "volume", 1), (float) cfg.getDouble(sound + "pitch", 1));
            return new BallEffect(particles, audio);
        }
        catch (IllegalArgumentException e)
        {
            plugin.getLogger().warning("Invalid effect " + cfg.getCurrentPath() + "." + path + ": " + e.getMessage());
            return fallback != null ? fallback : new BallEffect(new ParticleData("FLAME", 10),
                    new SoundData("ENTITY_EXPERIENCE_ORB_PICKUP", 1, 1));
        }
    }

    private void prepareRecipe(Ball ball, ConfigurationSection cfg)
    {
        try
        {
            ItemStack result = ball.getItemStack();
            int amount = cfg.getInt("amount", 1);
            if (amount < 1 || amount > result.getMaxStackSize())
                throw new IllegalArgumentException("invalid result amount " + amount);
            result.setAmount(amount);
            NamespacedKey key = new NamespacedKey(plugin, ball.name.toLowerCase(Locale.ROOT));
            ShapedRecipe recipe = new ShapedRecipe(key, result);
            String[] shape = cfg.getStringList("pattern").stream().map(line -> line.replace('X', ' ')).toArray(String[]::new);
            recipe.shape(shape);
            ConfigurationSection ingredients = cfg.getConfigurationSection("ingredients");
            String symbols = String.join("", shape).replace(" ", "");
            if (ingredients == null || symbols.isEmpty()) throw new IllegalArgumentException("missing ingredients");
            for (char symbol : symbols.toCharArray())
            {
                String name = ingredients.getString(Character.toString(symbol));
                Material ingredient = name == null ? null : Material.matchMaterial(name);
                if (ingredient == null || !ingredient.isItem() || ingredient.isAir())
                    throw new IllegalArgumentException("invalid material for '" + symbol + "': " + name);
                recipe.setIngredient(symbol, ingredient);
            }
            ball.setRecipe(recipe);
        }
        catch (IllegalArgumentException e)
        {
            plugin.getLogger().warning("Skipping recipe for " + ball.name + ": " + e.getMessage());
        }
    }

    /** Invoked on the global thread only after all three files have been parsed. */
    void activate()
    {
        PluginManager manager = Bukkit.getPluginManager();
        for (Ball ball : balls)
        {
            for (String prefix : List.of(Constants.Permissions.USER_CRAFT, Constants.Permissions.USER_BUY))
            {
                String node = prefix + "." + ball.name;
                if (manager.getPermission(node) == null)
                {
                    Permission permission = new Permission(node, PermissionDefault.TRUE);
                    manager.addPermission(permission);
                    addedPermissions.add(permission);
                }
            }
            if (ball.recipe == null) continue;
            if (!Bukkit.addRecipe(ball.recipe))
                throw new IllegalStateException("Could not register recipe " + ball.recipe.getKey());
            addedRecipes.add(ball.recipe.getKey());
        }
    }

    void cleanup()
    {
        for (NamespacedKey recipe : addedRecipes) Bukkit.removeRecipe(recipe);
        addedRecipes.clear();
        PluginManager manager = Bukkit.getPluginManager();
        for (Permission permission : addedPermissions)
            if (manager.getPermission(permission.getName()) == permission) manager.removePermission(permission);
        addedPermissions.clear();
    }

    public boolean exists(String name) { return byKey(name) != null; }

    public ItemStack getOriginalItemStack(String name)
    {
        Ball ball = byKey(name);
        return ball == null ? null : ball.getItemStack();
    }

    public Ball byItemStack(ItemStack stack)
    {
        return byKey(Ball.getName(stack));
    }

    public Ball byKey(String name)
    {
        return name == null ? null : byName.get(name);
    }

    public List<String> getKeys(String partial)
    {
        return balls.stream().map(ball -> ball.name).filter(name -> name.toLowerCase(Locale.ROOT).contains(partial)).toList();
    }

    /** Nine slots in row order, including the empty cells of non-square patterns. */
    public List<ItemStack> getRecipeItems(ItemStack stack)
    {
        Ball ball = byItemStack(stack);
        if (ball == null || ball.recipe == null) return null;
        Map<Character, RecipeChoice> ingredients = ball.recipe.getChoiceMap();
        String[] shape = ball.recipe.getShape();
        List<ItemStack> items = new ArrayList<>(9);
        for (int i = 0; i < 9; i++)
        {
            int row = i / 3, col = i % 3;
            char symbol = row < shape.length && col < shape[row].length() ? shape[row].charAt(col) : ' ';
            items.add(ingredients.get(symbol) instanceof RecipeChoice.MaterialChoice choice
                    ? new ItemStack(choice.getChoices().getFirst()) : null);
        }
        return items;
    }
}
