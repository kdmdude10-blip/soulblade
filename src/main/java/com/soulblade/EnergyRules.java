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

    // ---- Passive recovery (percent) ----
    // Normal: +1 every 5 s. Standing still for 5 s: +1 every 1 s. Sleeping in a bed: +1 every 0.25 s.
    // Passive gain has no upper limit.
    public static final int REGEN_INTERVAL_TICKS = 100;
    public static final int REGEN_STILL_INTERVAL_TICKS = 20;
    public static final int REGEN_SLEEP_INTERVAL_TICKS = 5;
    public static final int STILL_TICKS_NEEDED = 100;
    public static final int REGEN_AMOUNT = 2;
    public static final int KIMONO_MULTIPLIER = 2;      // wearing the black kimono multiplies passive recovery

    // ---- Slash charging (all controlled by how long you hold right click) ----
    public static final int MIN_ENERGY_TO_FIRE = 10;    // need at least this much energy to start charging
    public static final int STEP_TICKS = 10;            // every 0.5 s of holding is one "step"
    public static final int FULL_CHARGE_TICKS = 100;    // 5 s = 20 hearts (used by the HUD bar)
    public static final int MAX_STEPS = 40;             // safety cap: 20 s of charge
    public static final double ENERGY_PER_HEART = 1.5;  // how much energy each heart of damage costs
    public static final double MAX_RANGE = 100.0;
    public static final int COOLDOWN_TICKS = 15;
    public static final int FAST_CHARGE_MULTIPLIER = 2;   // holding the fast-charge key (default: mouse button 4) charges this much faster

    // ---- Breaking blocks costs energy, paid as the slash flies. Tougher blocks cost more. ----
    // When you run out of energy the slash keeps flying and hurting things, but stops breaking blocks.
    // A slash breaks blocks once it hits for BREAK_MIN_HEARTS hearts (that's a 2 second hold). Weaker slashes break nothing.
    // Tougher blocks don't need a harder hit (BREAK_HEARTS_PER_HARDNESS = 0) but they cost more energy.
    public static final double BREAK_MIN_HEARTS = 8.0;
    public static final double BREAK_HEARTS_PER_HARDNESS = 0.0;
    public static final float BLOCK_DROP_CHANCE = 0.05f;   // only 5% of blocks the slash breaks drop as items
    public static final double BREAK_COST = 0.01;          // energy per normal block (dirt, stone, ...)
    public static final double BREAK_COST_TOUGH = 0.04;    // energy per very tough block (obsidian, ancient debris, ...)
    public static final float TOUGH_HARDNESS = 20.0f;

    public static int stepsFor(int heldTicks) { return heldTicks / STEP_TICKS; }

    /** The most steps your energy can pay for (cost per step = 2 hearts = 3 energy). Unlimited mode ignores energy. */
    public static int maxStepsAffordable(int energy, boolean unlimited) {
        if (unlimited) return MAX_STEPS;
        return Math.min(MAX_STEPS, (int) (energy / (2.0 * ENERGY_PER_HEART)));
    }

    /** The step you actually get: how long you held, limited by what your energy can pay for. */
    public static int effectiveSteps(int heldTicks, int energy, boolean unlimited) {
        return Math.min(stepsFor(heldTicks), maxStepsAffordable(energy, unlimited));
    }

    /** 1s = 4 hearts, 1.5s = 6, 2s = 8 ... +2 hearts every 0.5 s, 5s = 20 hearts. A quick tap is 1 heart. */
    public static float hearts(int steps) { return steps <= 0 ? 1.0f : 2.0f * steps; }

    /** 1s = 5 blocks, 1.5s = 10, 2s = 15 ... +5 blocks every 0.5 s, 5s = 45 blocks. */
    public static double range(int steps) {
        if (steps <= 0) return 2.5;
        if (steps == 1) return 3.0;
        return Math.min(MAX_RANGE, 5.0 * (steps - 1));
    }

    /** Size of the crescent (visual and hit width). */
    public static double radius(int steps) { return Math.min(10.0, 2.4 + 0.16 * hearts(steps)); }

    /** Energy the shot costs. */
    public static int cost(int steps) { return (int) Math.ceil(hearts(steps) * ENERGY_PER_HEART); }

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
