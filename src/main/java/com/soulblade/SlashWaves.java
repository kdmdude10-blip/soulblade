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
 * The slash is a gold crescent that flies forward, hitting everything it passes through once.
 * How hard and how far depends on your energy and on how long you charged.
 */
public final class SlashWaves {
    private SlashWaves() {}

    private static final double SPEED = 1.0;                       // blocks per tick
    private static final double MAX_ANGLE = Math.toRadians(68);    // how tall the crescent is

    private static final class Wave {
        ServerLevel level;
        UUID owner;
        Vec3 front, dir, right, up;
        double traveled, range, radius;
        float damage;
        final Set<UUID> hit = new HashSet<>();
    }

    private static final List<Wave> ACTIVE = new ArrayList<>();

    public static void spawn(ServerLevel level, ServerPlayer player, float damage, double range, double radius) {
        Wave w = new Wave();
        w.level = level;
        w.owner = player.getUUID();
        w.dir = player.getLookAngle().normalize();
        Vec3 right = w.dir.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1.0E-4) right = new Vec3(1, 0, 0);
        w.right = right.normalize();
        w.up = w.right.cross(w.dir).normalize();
        w.radius = radius;
        w.range = range;
        w.damage = damage;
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

            // blocked by a wall?
            Vec3 next = w.front.add(w.dir.scale(SPEED));
            BlockPos bp = BlockPos.containing(next);
            BlockState state = w.level.getBlockState(bp);
            if (!state.getCollisionShape(w.level, bp).isEmpty()) {
                it.remove();
                continue;
            }

            w.front = next;
            w.traveled += SPEED;
            drawCrescent(w);
            damage(w, owner);

            if (w.traveled >= w.range) it.remove();
        }
    }

    public static void clear() { ACTIVE.clear(); }

    private static void drawCrescent(Wave w) {
        Vec3 center = w.front.subtract(w.dir.scale(w.radius)); // arc is part of a circle behind the apex
        CommandSourceStack src = Cmd.source(w.level, w.front);
        // two gold arcs: a bright outer edge and a deeper gold inner arc (shorter, so the tips are sharp)
        for (int layer = 0; layer < 2; layer++) {
            double r = w.radius - layer * 0.28;
            double maxA = MAX_ANGLE * (1.0 - layer * 0.12);
            double step = 0.34 / r;
            for (double a = -maxA; a <= maxA; a += step) {
                Vec3 p = center.add(w.dir.scale(r * Math.cos(a))).add(w.up.scale(r * Math.sin(a)));
                if (layer == 0) {
                    Cmd.goldDust(w.level, src, p.x, p.y, p.z, 1.0f, 0.88f, 0.30f, 1.5f);
                } else {
                    Cmd.goldDust(w.level, src, p.x, p.y, p.z, 1.0f, 0.66f, 0.06f, 1.2f);
                }
            }
        }
        // a few gold sparkles trailing behind
        Vec3 tip = center.add(w.dir.scale(w.radius));
        w.level.sendParticles(ParticleTypes.WAX_ON, tip.x, tip.y, tip.z, 4, 0.2, w.radius * 0.55, 0.2, 0.0);
    }

    private static void damage(Wave w, ServerPlayer owner) {
        double reach = w.radius + 1.5;
        AABB box = new AABB(w.front, w.front).inflate(reach);
        double halfHeight = w.radius * Math.sin(MAX_ANGLE) + 0.6;
        for (LivingEntity e : w.level.getEntitiesOfClass(LivingEntity.class, box,
                t -> t != owner && t.isAlive() && !owner.isAlliedTo(t))) {
            if (w.hit.contains(e.getUUID())) continue;
            Vec3 to = e.getBoundingBox().getCenter().subtract(w.front);
            double along = to.dot(w.dir);
            if (along > 1.5 || along < -w.radius) continue;
            if (Math.abs(to.dot(w.up)) > halfHeight) continue;
            if (Math.abs(to.dot(w.right)) > 1.6) continue;

            w.hit.add(e.getUUID());
            e.hurtServer(w.level, w.level.damageSources().playerAttack(owner), w.damage);
            e.knockback(Math.min(2.5, 0.5 + w.damage * 0.03), -w.dir.x, -w.dir.z);
        }
    }
}
