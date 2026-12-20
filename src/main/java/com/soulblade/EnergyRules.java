package com.soulblade;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;

/** All the tunable numbers live here. Change them and rebuild. */
public final class EnergyRules {
    private EnergyRules() {}

    // Energy gained per kill
    public static final int FARM_ANIMAL = 2;
    public static final int HOSTILE = 4;
    public static final int HOGLIN_PIGLIN = 3;
    public static final int ENDERMAN = 5;

    // Capacity / leveling
    public static final int BASE_CAPACITY = 100;
    public static final int CAPACITY_PER_LEVEL = 25;
    public static final int MAX_LEVEL = 10;
    public static final int KILLS_PER_LEVEL = 15;

    // Slash
    public static final int SLASH_COST = 50;
    public static final int SLASH_COOLDOWN_TICKS = 20;
    public static final float SLASH_BASE_DAMAGE = 8.0f;
    public static final float SLASH_DAMAGE_PER_LEVEL = 2.0f;
    public static final double SLASH_BASE_RANGE = 8.0;
    public static final double SLASH_RANGE_PER_LEVEL = 0.5;

    // Passive energy: +REGEN_AMOUNT every REGEN_INTERVAL_TICKS (100 ticks = 5 seconds)
    public static final int REGEN_INTERVAL_TICKS = 100;
    public static final int REGEN_AMOUNT = 1;

    public static int energyFor(LivingEntity e) {
        EntityType<?> type = e.getType();
        if (type == EntityType.ENDERMAN) return ENDERMAN;
        if (type == EntityType.HOGLIN || type == EntityType.PIGLIN || type == EntityType.PIGLIN_BRUTE) {
            return HOGLIN_PIGLIN;
        }
        MobCategory cat = type.getCategory();
        if (cat == MobCategory.MONSTER) return HOSTILE;      // zombies, creepers, skeletons, blazes...
        if (cat == MobCategory.CREATURE) return FARM_ANIMAL; // cows, pigs, sheep, chickens...
        return 0; // villagers, fish, bats, players, etc.
    }

    public static int capacity(int level) {
        return BASE_CAPACITY + CAPACITY_PER_LEVEL * (level - 1);
    }

    public static int levelForKills(int kills) {
        return Math.min(MAX_LEVEL, 1 + kills / KILLS_PER_LEVEL);
    }
}
