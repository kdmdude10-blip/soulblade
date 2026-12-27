package com.soulblade;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A quick dash in the direction you're facing. Costs energy, stops at walls. */
public final class FlashStep {
    private FlashStep() {}

    public static final double DISTANCE = 8.0;      // blocks
    public static final int COST = 5;               // energy (free in unlimited mode)
    public static final int COOLDOWN_TICKS = 40;    // 2 seconds

    /** True once you've had one of the swords. Saved with you and kept after death. */
    public static final AttachmentType<Boolean> LEARNED = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "flash_step_learned"),
            builder -> builder.persistent(Codec.BOOL).copyOnDeath().initializer(() -> Boolean.FALSE));

    /** Unlocks flash step the first time either sword is in your inventory. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getAttachedOrCreate(LEARNED)) continue;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack s = p.getInventory().getItem(i);
                if (s.is(SoulbladeMod.SOUL_GREATSWORD) || s.is(SoulbladeMod.HEAL_SWORD)) {
                    p.setAttached(LEARNED, Boolean.TRUE);
                    p.sendSystemMessage(Component.literal("You've learned Flash Step! Press R to use it.")
                            .withStyle(ChatFormatting.AQUA));
                    break;
                }
            }
        }
    }

    private static final Map<UUID, Integer> READY_AT = new HashMap<>();

    public static void clear() { READY_AT.clear(); }

    public static void use(ServerPlayer p) {
        if (!p.isAlive() || p.isSpectator() || p.isPassenger() || p.isSleeping()) return;
        ServerLevel level = (ServerLevel) p.level();
        int now = level.getServer().getTickCount();
        if (now < READY_AT.getOrDefault(p.getUUID(), 0)) return;

        if (!p.getAttachedOrCreate(LEARNED)) {
            p.displayClientMessage(Component.literal("Touch one of the swords first to learn Flash Step")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }

        PlayerEnergy e = PlayerEnergy.get(p);
        if (!e.unlimited() && e.energy() < COST) {
            p.displayClientMessage(Component.literal("Flash step needs " + COST + " energy")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        Vec3 look = p.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1.0E-4) return;              // looking straight up or down
        flat = flat.normalize();

        // walk forward in small steps (climbing up to one block) until something is in the way
        AABB box = p.getBoundingBox();
        Vec3 move = Vec3.ZERO;
        for (double d = 0.5; d <= DISTANCE; d += 0.5) {
            Vec3 next = new Vec3(flat.x * d, move.y, flat.z * d);
            if (level.noCollision(p, box.move(next))) move = next;
            else if (level.noCollision(p, box.move(next.add(0, 1.0, 0)))) move = next.add(0, 1.0, 0);
            else break;
        }
        if (move.horizontalDistance() < 1.0) return;        // right against a wall: don't charge for it

        Vec3 from = p.position();
        Vec3 to = from.add(move);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, from.x, from.y + 1.0, from.z, 15, 0.3, 0.7, 0.3, 0.02);
        p.teleportTo(to.x, to.y, to.z);
        p.resetFallDistance();
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, to.x, to.y + 1.0, to.z, 10, 0.3, 0.7, 0.3, 0.02);
        level.playSound(null, p.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7f, 1.6f);

        PlayerEnergy.spend(p, COST);
        READY_AT.put(p.getUUID(), now + COOLDOWN_TICKS);
    }
}
