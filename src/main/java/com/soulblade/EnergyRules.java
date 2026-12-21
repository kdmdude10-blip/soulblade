package com.soulblade;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;

/** All the tunable numbers live here. Change them and rebuild. Energy is in percent (100 = "full"), with no upper limit. */
public final class EnergyRules {
    private EnergyRules() {}

    // Energy gained per kill (percent)
    public static final int FARM_ANIMAL = 2;
    public static final int HOSTILE = 4;
    public static final int HOGLIN_PIGLIN = 3;
    public static final int ENDERMAN = 5;

    // Passive energy: +REGEN_AMOUNT every REGEN_INTERVAL_TICKS, but only up to PASSIVE_CAP percent.
    // Kills can push you far past that, with no limit.
    public static final int REGEN_INTERVAL_TICKS = 100;   // 5 seconds
    public static final int REGEN_AMOUNT = 1;
    public static final int PASSIVE_CAP = 100;

    // Slash
    public static final int MIN_ENERGY_TO_FIRE = 10;      // need at least this much energy to fire
    public static final int FULL_CHARGE_TICKS = 100;      // hold right click this long (5 s) for full power
    public static final double MIN_CHARGE_FRACTION = 0.15; // a quick tap still does this much of the full damage
    public static final int COST_MIN = 10;                // energy spent by a quick tap
    public static final int COST_FULL = 30;               // energy spent by a full charge
    public static final int COOLDOWN_TICKS = 15;

    /** Full-power damage in hearts for a given energy percent: 10% = 3, 50% = 15, 100% = 25, then +1 heart per extra 10%. */
    public static float hearts(double e) {
        if (e <= 10) return 3.0f;
        if (e <= 50) return (float) (3.0 + (e - 10) / 40.0 * 12.0);
        if (e <= 100) return (float) (15.0 + (e - 50) / 50.0 * 10.0);
        return (float) (25.0 + (e - 100) * 0.1);
    }

    /** How far a full-power slash flies, in blocks. Weak slashes don't go as far. */
    public static double slashRange(double e) {
        if (e <= 100) return 7.0 + (Math.max(e, 10) - 10) / 90.0 * 15.0;   // 7 blocks at 10%, 22 at 100%
        return Math.min(45.0, 22.0 + (e - 100) * 0.05);
    }

    /** Size of the crescent (just visual and hit width). */
    public static double slashRadius(double e) {
        double r = 2.0 + 1.6 * Math.min(e, 100) / 100.0;
        if (e > 100) r += Math.min(1.5, (e - 100) * 0.005);
        return r;
    }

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
}
