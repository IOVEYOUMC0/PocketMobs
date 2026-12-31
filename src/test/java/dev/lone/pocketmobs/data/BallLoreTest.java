package dev.lone.pocketmobs.data;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BallLoreTest {
    private static List<String> plain(List<Component> rendered) {
        for (Component line : rendered)
            assertEquals(TextDecoration.State.FALSE, line.decoration(TextDecoration.ITALIC));
        return rendered.stream().map(PlainTextComponentSerializer.plainText()::serialize).toList();
    }

    @Test
    void emptyTemplateRepeatsTheWholeLineAndUsesTheIssuedMaximum() {
        var template = new BallLore(List.of("&a{lore-usages}: &f{usages}&7/&f{max-usages}", "",
                "<yellow>{catch-chance}", "[{catchable-mobs}]"), key -> Component.text("次数"), false);
        var rows = List.<Component>of(Component.text("Pig"), Component.text("Cow"));
        assertEquals(List.of("次数: 3/4", "", "72.5%", "[Pig]", "[Cow]"),
                plain(template.render(3, 4, 72.5, Component.empty(), 0, rows)));
        assertEquals(List.of("次数: ∞/∞", "", "100.0%"),
                plain(template.render(-1, -1, 100, Component.empty(), 0, List.of())));
    }

    @Test
    void mobNamesAreLiteralAndDetailsExpandInPlace() {
        var template = new BallLore(List.of("<green>{lore-mob-name}: {mob-name} ({mob-life})",
                "&7[{mob-details}]", "{usages}/{max-usages}"), key -> Component.text("Name"), true);
        var rows = List.<Component>of(Component.text("Warm"), Component.text("Saddled"));
        Component name = Component.text("{usages}<red>&c小猪");
        assertEquals(List.of("Name: {usages}<red>&c小猪 (4.5)", "[Warm]", "[Saddled]", "0/1"),
                plain(template.render(0, 1, 50, name, 4.5, rows)));
        Component translated = Component.translatable("entity.minecraft.pig");
        var lore = template.render(0, 1, 50, translated, 4.5, List.of());
        assertTrue(lore.getFirst().toString().contains("entity.minecraft.pig"));
        assertEquals(2, lore.size());
    }
}
