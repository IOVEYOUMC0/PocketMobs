package dev.lone.pocketmobs;

import org.bukkit.entity.Axolotl;
import org.bukkit.entity.Cat;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fox;
import org.bukkit.entity.Frog;
import org.bukkit.entity.Llama;
import org.bukkit.entity.MushroomCow;
import org.bukkit.entity.Panda;
import org.bukkit.entity.Parrot;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Rabbit;
import org.bukkit.entity.Salmon;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Sittable;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.TropicalFish;
import org.bukkit.entity.Wolf;

/** Compact, display-only traits. The native payload remains the authority for release. */
final class CaughtMobVariantSupport
{
    private CaughtMobVariantSupport() {}

    static void saveVariantData(CaughtMob mob, Entity entity)
    {
        StringBuilder data = new StringBuilder();
        if (entity instanceof Tameable pet && pet.isTamed() && mob.horseData == null)
        {
            data.append("tamed:true;");
            if (pet instanceof Sittable sitter && sitter.isSitting()) data.append("sitting:true;");
        }

        String variant = switch (entity)
        {
            case Cat cat -> {
                if (cat.isTamed()) data.append("collar:").append(cat.getCollarColor().name()).append(';');
                yield cat.getCatType().getKey().getKey();
            }
            case Wolf wolf -> {
                if (wolf.isTamed()) data.append("collar:").append(wolf.getCollarColor().name()).append(';');
                if (wolf.isAngry()) data.append("angry:true;");
                yield "wolf_" + wolf.getVariant().getKey().getKey();
            }
            case Pig pig -> pig.getVariant().getKey().getKey();
            case Cow cow -> cow.getVariant().getKey().getKey();
            case Chicken chicken -> chicken.getVariant().getKey().getKey();
            case Sheep sheep -> sheep.getColor() == null ? null : sheep.getColor().name();
            case MushroomCow cow -> cow.getVariant().name();
            case Parrot parrot -> parrot.getVariant().name();
            case Rabbit rabbit -> rabbit.getRabbitType().name();
            case Fox fox -> fox.getFoxType().name() + "_fox";
            case Panda panda -> {
                data.append("main_gene:").append(panda.getMainGene().name()).append(';');
                data.append("hidden_gene:").append(panda.getHiddenGene().name()).append(';');
                yield null;
            }
            case TropicalFish fish -> {
                data.append("body_color:").append(fish.getBodyColor().name()).append(';');
                data.append("pattern_color:").append(fish.getPatternColor().name()).append(';');
                yield fish.getPattern().name();
            }
            case Salmon salmon -> salmon.getVariant().name();
            case Axolotl axolotl -> axolotl.getVariant().name();
            case Frog frog -> frog.getVariant().getKey().getKey();
            case Llama llama -> llama.getColor().name();
            default -> null;
        };
        if (variant != null) data.append("variant:").append(variant).append(';');
        if (!data.isEmpty()) mob.variantData = data.toString();
    }
}
