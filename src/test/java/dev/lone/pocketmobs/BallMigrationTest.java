package dev.lone.pocketmobs;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class BallMigrationTest
{
    @Test
    void v1MigrationOnlyAddsMissingLoreToExistingBundledBalls() throws Exception
    {
        var defaults = new YamlConfiguration();
        try (var reader = new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream("/balls.yml")),
                StandardCharsets.UTF_8))
        {
            defaults.load(reader);
        }
        assertEquals(2, defaults.getInt("balls-config-version"));
        var balls = new YamlConfiguration();
        balls.loadFromString("""
                farm_ball:
                  catch-success: 3.5
                  lore: ["custom"]
                friend_ball:
                  filled-lore: []
                custom:
                  max-usages: 6
                """);
        BallsManager.migrateLore(balls, defaults.getConfigurationSection("balls"));
        assertEquals(3, balls.getKeys(false).size());
        assertEquals(3.5, balls.getDouble("farm_ball.catch-success"));
        assertEquals(List.of("custom"), balls.getStringList("farm_ball.lore"));
        assertFalse(balls.getStringList("farm_ball.filled-lore").isEmpty());
        assertFalse(balls.contains("farm_ball.craft-recipe"));
        assertTrue(balls.getStringList("friend_ball.filled-lore").isEmpty());
        assertFalse(balls.getStringList("friend_ball.lore").isEmpty());
        assertFalse(balls.contains("custom.lore"));
        assertEquals(6, balls.getInt("custom.max-usages"));
    }

    @Test
    void malformedLoreDoesNotSilentlyFallBack() throws Exception
    {
        var ball = new YamlConfiguration();
        ball.loadFromString("lore: 5");
        assertThrows(IllegalArgumentException.class, () -> BallsManager.validateRules(ball));
        ball.loadFromString("filled-lore: [false]");
        assertThrows(IllegalArgumentException.class, () -> BallsManager.validateRules(ball));
    }
}
