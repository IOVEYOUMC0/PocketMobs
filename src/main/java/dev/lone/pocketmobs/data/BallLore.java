package dev.lone.pocketmobs.data;

import dev.lone.pocketmobs.utils.CustomConfigFile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Parse colors and language labels on reload. Mob names are components, never template markup. */
final class BallLore
{
    private static final Pattern LABEL = Pattern.compile("\\{(lore-[a-z-]+)}");
    private static final Pattern VALUE = Pattern.compile("\\{(usages|max-usages|catch-chance|mob-name|mob-life|mob-details|catchable-mobs)}");
    private record Line(Component text, boolean dynamic, boolean repeat) {}
    private final List<Line> lines;

    BallLore(List<String> template, Function<String, Component> translate, boolean filled)
    {
        TextReplacementConfig labels = TextReplacementConfig.builder().match(LABEL)
                .replacement((match, builder) -> translate.apply(match.group(1))).build();
        String repeat = filled ? "{mob-details}" : "{catchable-mobs}";
        lines = template.stream().map(raw -> {
            Component text = LegacyComponentSerializer.legacySection().deserialize(CustomConfigFile.renderColors(raw))
                    .replaceText(labels).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
            return new Line(text, VALUE.matcher(raw).find(), raw.contains(repeat));
        }).toList();
    }

    List<Component> render(int uses, int maximum, double chance, Component mobName, double health, List<Component> rows)
    {
        List<Component> result = new ArrayList<>();
        for (Line line : lines)
        {
            if (!line.dynamic)
            {
                result.add(line.text);
                continue;
            }
            int count = line.repeat ? rows.size() : 1;
            for (int i = 0; i < count; i++)
            {
                Component row = line.repeat ? rows.get(i) : Component.empty();
                Component rendered = line.text.replaceText(config -> config.match(VALUE)
                        .replacement((match, builder) -> switch (match.group(1))
                        {
                            case "usages" -> builder.content(counter(uses));
                            case "max-usages" -> builder.content(counter(maximum));
                            case "catch-chance" -> builder.content(chance + "%");
                            case "mob-life" -> builder.content(Double.toString(health));
                            case "mob-name" -> mobName;
                            default -> row;
                        }));
                result.add(rendered.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            }
        }
        return result;
    }

    private static String counter(int uses)
    {
        return uses < 0 ? "∞" : Integer.toString(uses);
    }
}
