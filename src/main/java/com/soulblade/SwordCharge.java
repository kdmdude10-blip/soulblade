package com.soulblade;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/**
 * Hold right click with the sword to charge, let go to fire.
 * Every 0.5 s of holding adds 2 hearts of damage and 5 blocks of range:
 *   1 s = 4 hearts / 5 blocks, 1.5 s = 6 hearts / 10 blocks ... 5 s = 20 hearts / 45 blocks.
 * You can keep charging past 5 s as long as your energy can pay for it.
 */
public final class SwordCharge {
    private SwordCharge() {}

    private static final Map<UUID, Integer> CHARGE = new HashMap<>();
    private static final Set<UUID> FAST = new HashSet<>();   // players holding the fast-charge key

    public static void setFast(UUID id, boolean fast) {
        if (fast) FAST.add(id); else FAST.remove(id);
    }

    public static void tick(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            boolean using = p.isUsingItem() && p.getUseItem().getItem() instanceof SoulGreatsword;
            if (using) {
                int inc = FAST.contains(id) ? EnergyRules.FAST_CHARGE_MULTIPLIER : 1;
                int prev = CHARGE.getOrDefault(id, 0);
                int t = prev + inc;
                CHARGE.put(id, t);
                chargeFeedback(p, prev, t);
            } else if (CHARGE.containsKey(id)) {
                int ticks = CHARGE.remove(id);
                ItemStack sword = heldSword(p);
                if (sword != null) fire(p, sword, ticks);
            }
        }
        CHARGE.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        FAST.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    private static void chargeFeedback(ServerPlayer p, int prevTicks, int t) {
        int held = EnergyRules.stepsFor(t);
        if (held < 1 || held == EnergyRules.stepsFor(prevTicks)) return;   // only when a new step is reached
        PlayerEnergy e = PlayerEnergy.get(p);
        int afford = EnergyRules.maxStepsAffordable(e.energy(), e.unlimited());
        ServerLevel level = (ServerLevel) p.level();
        if (held <= afford) {
            float pitch = Math.min(2.0f, 0.7f + 0.07f * held);
            level.playSound(null, p.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8f, pitch);
            level.sendParticles(ParticleTypes.WAX_ON, p.getX(), p.getY() + 1.0, p.getZ(),
                    6 + held, 0.5, 0.7, 0.5, 0.0);
        } else if (held == afford + 1) {
            p.displayClientMessage(Component.literal("Max charge for your energy").withStyle(ChatFormatting.GOLD), true);
        }
    }

    private static ItemStack heldSword(ServerPlayer p) {
        if (p.getMainHandItem().getItem() instanceof SoulGreatsword) return p.getMainHandItem();
        if (p.getOffhandItem().getItem() instanceof SoulGreatsword) return p.getOffhandItem();
        return null;
    }

    private static void fire(ServerPlayer p, ItemStack sword, int heldTicks) {
        PlayerEnergy e = PlayerEnergy.get(p);
        if (!e.unlimited() && e.energy() < EnergyRules.MIN_ENERGY_TO_FIRE) {
            p.displayClientMessage(Component.literal("Need at least " + EnergyRules.MIN_ENERGY_TO_FIRE
                    + " energy (you have " + e.energy() + ")").withStyle(ChatFormatting.RED), true);
            return;
        }

        int steps = EnergyRules.effectiveSteps(heldTicks, e.energy(), e.unlimited());
        float hearts = EnergyRules.hearts(steps);
        float damage = hearts * 2.0f;                       // 1 heart = 2 health
        double range = EnergyRules.range(steps);
        double radius = EnergyRules.radius(steps);
        int cost = EnergyRules.cost(steps);

        PlayerEnergy.spend(p, cost);
        SlashWaves.spawn((ServerLevel) p.level(), p, damage, range, radius, e.shape());
        p.getCooldowns().addCooldown(sword, EnergyRules.COOLDOWN_TICKS);
    }
}
