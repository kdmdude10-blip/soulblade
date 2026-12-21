package com.soulblade;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/**
 * Hold right click with the sword to charge. Let go to fire.
 * Damage depends on your energy (10% = 3 hearts, 50% = 15, 100% = 25, and it keeps growing)
 * and is scaled by how long you held (5 seconds = full power).
 */
public final class SwordCharge {
    private SwordCharge() {}

    private static final Map<UUID, Integer> CHARGE = new HashMap<>();

    public static void tick(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            boolean using = p.isUsingItem() && p.getUseItem().getItem() instanceof SoulGreatsword;
            if (using) {
                int t = CHARGE.merge(id, 1, Integer::sum);
                ServerLevel level = (ServerLevel) p.level();
                if (t % 4 == 0) {
                    double spread = 0.35 + 0.5 * Math.min(1.0, t / (double) EnergyRules.FULL_CHARGE_TICKS);
                    level.sendParticles(ParticleTypes.WAX_ON, p.getX(), p.getY() + 1.0, p.getZ(),
                            2, spread, 0.6, spread, 0.0);
                }
                if (t == EnergyRules.FULL_CHARGE_TICKS) {
                    level.playSound(null, p.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP,
                            SoundSource.PLAYERS, 1.0f, 1.6f);
                    level.sendParticles(ParticleTypes.WAX_ON, p.getX(), p.getY() + 1.0, p.getZ(),
                            30, 0.6, 0.8, 0.6, 0.0);
                }
            } else if (CHARGE.containsKey(id)) {
                int ticks = CHARGE.remove(id);
                ItemStack sword = heldSword(p);
                if (sword != null) fire(p, sword, ticks);
            }
        }
        CHARGE.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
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
                    + "% energy (you have " + e.energy() + "%)").withStyle(ChatFormatting.RED), true);
            return;
        }

        double energy = e.unlimited() ? Math.max(e.energy(), 100) : e.energy();
        double c = Math.min(1.0, heldTicks / (double) EnergyRules.FULL_CHARGE_TICKS);
        double power = EnergyRules.MIN_CHARGE_FRACTION + (1.0 - EnergyRules.MIN_CHARGE_FRACTION) * c;

        float hearts = EnergyRules.hearts(energy);
        float damage = (float) (hearts * 2.0 * power);                       // 1 heart = 2 health
        double range = EnergyRules.slashRange(energy) * (0.4 + 0.6 * c);
        double radius = EnergyRules.slashRadius(energy) * (0.6 + 0.4 * c);
        int cost = (int) Math.round(EnergyRules.COST_MIN + (EnergyRules.COST_FULL - EnergyRules.COST_MIN) * c);

        PlayerEnergy.spend(p, cost);
        SlashWaves.spawn((ServerLevel) p.level(), p, damage, range, radius);
        p.getCooldowns().addCooldown(sword, EnergyRules.COOLDOWN_TICKS);
    }
}
