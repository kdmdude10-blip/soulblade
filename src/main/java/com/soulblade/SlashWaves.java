package com.soulblade;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The slash is a gold crescent that flies forward. It breaks the blocks it passes through,
 * flies through water, and hits every creature it passes once.
 * The crescent can be turned: vertical, diagonal, sideways, diagonal the other way (press G).
 */
public final class SlashWaves {
    private SlashWaves() {}

    private static final double MAX_ANGLE = Math.toRadians(68);    // how long the crescent is
    private static final boolean BREAK_BLOCKS = true;
    private static final boolean DROP_BLOCKS = true;
    /** Slash roll in degrees for each angle mode: vertical, diagonal /, sideways, diagonal \ */
    private static final double[] ROLL_DEGREES = {0, 45, 90, -45};

    private static final class Wave {
        ServerLevel level;
        UUID owner;
        Vec3 front, dir, lat, perp;   // lat = the long axis of the crescent, perp = its width axis
        double traveled, range, radius, speed;
        float damage;
        final Set<UUID> hit = new HashSet<>();
    }

    private static final List<Wave> ACTIVE = new ArrayList<>();

    public static void spawn(ServerLevel level, ServerPlayer player, float damage, double range, double radius, int angleMode) {
        Wave w = new Wave();
        w.level = level;
        w.owner = player.getUUID();
        w.dir = player.getLookAngle().normalize();
        Vec3 right = w.dir.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1.0E-4) right = new Vec3(1, 0, 0);
        right = right.normalize();
        Vec3 up = right.cross(w.dir).normalize();
        double roll = Math.toRadians(ROLL_DEGREES[Math.floorMod(angleMode, ROLL_DEGREES.length)]);
        w.lat = up.scale(Math.cos(roll)).add(right.scale(Math.sin(roll))).normalize();
        w.perp = right.scale(Math.cos(roll)).subtract(up.scale(Math.sin(roll))).normalize();
        w.radius = radius;
        w.range = range;
        w.damage = damage;
        w.speed = Math.max(1.0, Math.min(3.0, range / 30.0));   // long slashes fly faster
        w.front = player.getEyePosition().add(w.dir.scale(1.5)).add(0, -0.3, 0);
        ACTIVE.add(w);

        level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP,
                SoundSource.PLAYERS, 1.0f, 1.0f);
    }

    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) return;
        Iterator<Wave> it = ACTIVE.iterator();
        while (it.hasNext()) {
            Wave w = it.next();
            ServerPlayer owner = server.getPlayerList().getPlayer(w.owner);
            if (owner == null || owner.level() != w.level) { it.remove(); continue; }

            // move in steps of at most one block so nothing is skipped
            int sub = (int) Math.ceil(w.speed);
            double stepLen = w.speed / sub;
            for (int i = 0; i < sub; i++) {
                w.front = w.front.add(w.dir.scale(stepLen));
                w.traveled += stepLen;
                if (BREAK_BLOCKS) breakBlocks(w, owner);
                damage(w, owner);
            }
            drawCrescent(w);

            if (w.traveled >= w.range) it.remove();
        }
    }

    public static void clear() { ACTIVE.clear(); }

    private static Vec3 arcPoint(Wave w, Vec3 center, double r, double a) {
        return center.add(w.dir.scale(r * Math.cos(a))).add(w.lat.scale(r * Math.sin(a)));
    }

    private static void breakBlocks(Wave w, ServerPlayer owner) {
        Vec3 center = w.front.subtract(w.dir.scale(w.radius));
        Set<Long> seen = new HashSet<>();
        double step = 0.6 / w.radius;
        for (double a = -MAX_ANGLE; a <= MAX_ANGLE; a += step) {
            breakAt(w, owner, arcPoint(w, center, w.radius, a), seen);
            breakAt(w, owner, arcPoint(w, center, w.radius - 0.6, a * 0.88), seen);
        }
        breakAt(w, owner, w.front, seen);
    }

    private static void breakAt(Wave w, ServerPlayer owner, Vec3 p, Set<Long> seen) {
        BlockPos bp = BlockPos.containing(p);
        if (!seen.add(bp.asLong())) return;
        BlockState state = w.level.getBlockState(bp);
        if (state.isAir()) return;
        if (!state.getFluidState().isEmpty()) return;                    // water and lava are left alone (the slash flies through)
        if (state.getDestroySpeed(w.level, bp) < 0) return;              // bedrock and other unbreakable blocks
        if (state.is(SoulbladeMod.SOUL_ANVIL)) return;                   // never break the forge
        w.level.destroyBlock(bp, DROP_BLOCKS, owner);
    }

    private static void drawCrescent(Wave w) {
        Vec3 center = w.front.subtract(w.dir.scale(w.radius)); // arc is part of a circle behind the apex
        CommandSourceStack src = Cmd.source(w.level, w.front);
        for (int layer = 0; layer < 2; layer++) {
            double r = w.radius - layer * 0.28;
            double maxA = MAX_ANGLE * (1.0 - layer * 0.12);
            double step = 0.34 / r;
            for (double a = -maxA; a <= maxA; a += step) {
                Vec3 p = arcPoint(w, center, r, a);
                if (layer == 0) {
                    Cmd.goldDust(w.level, src, p.x, p.y, p.z, 1.0f, 0.88f, 0.30f, 1.5f);
                } else {
                    Cmd.goldDust(w.level, src, p.x, p.y, p.z, 1.0f, 0.66f, 0.06f, 1.2f);
                }
            }
        }
        Vec3 tip = center.add(w.dir.scale(w.radius));
        w.level.sendParticles(ParticleTypes.WAX_ON, tip.x, tip.y, tip.z, 4, 0.25, 0.25, 0.25, 0.0);
    }

    private static void damage(Wave w, ServerPlayer owner) {
        double reach = w.radius + 2.0;
        AABB box = new AABB(w.front, w.front).inflate(reach);
        double halfLong = w.radius * Math.sin(MAX_ANGLE) + 0.6;
        for (LivingEntity e : w.level.getEntitiesOfClass(LivingEntity.class, box,
                t -> t != owner && t.isAlive() && !owner.isAlliedTo(t))) {
            if (w.hit.contains(e.getUUID())) continue;
            Vec3 to = e.getBoundingBox().getCenter().subtract(w.front);
            double along = to.dot(w.dir);
            if (along > 1.8 || along < -w.radius) continue;
            if (Math.abs(to.dot(w.lat)) > halfLong) continue;
            if (Math.abs(to.dot(w.perp)) > 1.6) continue;

            w.hit.add(e.getUUID());
            e.hurtServer(w.level, w.level.damageSources().playerAttack(owner), w.damage);
            e.knockback(Math.min(2.5, 0.5 + w.damage * 0.03), -w.dir.x, -w.dir.z);
        }
    }
}
