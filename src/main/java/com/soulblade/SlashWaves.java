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
 * The slash flies forward in the exact shape you drew. It breaks blocks it passes through (that costs energy),
 * flies through water, and hits every creature it passes once.
 */
public final class SlashWaves {
    private SlashWaves() {}

    private static final boolean BREAK_BLOCKS = true;
    private static final boolean DROP_BLOCKS = true;

    private static final class Wave {
        ServerLevel level;
        UUID owner;
        Vec3 front, dir, right, up;
        double traveled, range, speed, extent;
        float damage;
        double[] sx, sy, sf;          // the drawn shape in blocks: right, up, and forward offset
        double[] dx, dy, df;          // the same shape, filled in with extra points for particles and breaking
        double breakDebt;             // energy owed for blocks broken so far (whole units are paid as we go)
        final Set<UUID> hit = new HashSet<>();
    }

    private static final List<Wave> ACTIVE = new ArrayList<>();

    public static void spawn(ServerLevel level, ServerPlayer player, float damage, double range, double radius,
                             List<Integer> shape) {
        Wave w = new Wave();
        w.level = level;
        w.owner = player.getUUID();
        w.dir = player.getLookAngle().normalize();
        Vec3 right = w.dir.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1.0E-4) right = new Vec3(1, 0, 0);
        w.right = right.normalize();
        w.up = w.right.cross(w.dir).normalize();
        w.range = range;
        w.damage = damage;
        w.speed = Math.max(1.0, Math.min(3.0, range / 30.0));   // long slashes fly faster
        w.front = player.getEyePosition().add(w.dir.scale(1.5)).add(0, -0.3, 0);

        buildShape(w, shape, radius * 1.1);
        ACTIVE.add(w);

        level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP,
                SoundSource.PLAYERS, 1.0f, 1.0f);
    }

    /** Turns the drawn points (-100..100) into blocks, bends the tips back a little (crescent feel) and fills in gaps. */
    private static void buildShape(Wave w, List<Integer> shape, double half) {
        int n;
        double[] rx, ry;
        if (shape == null || shape.size() < 6) {            // nothing drawn yet: an upright cut
            n = 2;
            rx = new double[]{0, 0};
            ry = new double[]{-100, 100};
        } else {
            n = shape.size() / 2;
            rx = new double[n];
            ry = new double[n];
            for (int i = 0; i < n; i++) { rx[i] = shape.get(i * 2); ry[i] = shape.get(i * 2 + 1); }
        }
        w.extent = half;
        w.sx = new double[n]; w.sy = new double[n]; w.sf = new double[n];
        for (int i = 0; i < n; i++) {
            w.sx[i] = rx[i] / 100.0 * half;
            w.sy[i] = ry[i] / 100.0 * half;
            double r = Math.min(1.5, Math.hypot(w.sx[i], w.sy[i]) / half);
            w.sf[i] = -0.35 * half * r * r;                    // tips trail behind the middle
        }
        // path length -> spacing so very big shapes don't flood the server with particles
        double len = 0;
        for (int i = 1; i < n; i++) len += Math.hypot(w.sx[i] - w.sx[i - 1], w.sy[i] - w.sy[i - 1]);
        double spacing = Math.max(0.4, len / 55.0);
        List<double[]> dense = new ArrayList<>();
        for (int i = 0; i < n - 1; i++) {
            double seg = Math.hypot(w.sx[i + 1] - w.sx[i], w.sy[i + 1] - w.sy[i]);
            int steps = Math.max(1, (int) Math.ceil(seg / spacing));
            for (int k = 0; k < steps; k++) {
                double t = k / (double) steps;
                dense.add(new double[]{
                        w.sx[i] + (w.sx[i + 1] - w.sx[i]) * t,
                        w.sy[i] + (w.sy[i + 1] - w.sy[i]) * t,
                        w.sf[i] + (w.sf[i + 1] - w.sf[i]) * t});
            }
        }
        dense.add(new double[]{w.sx[n - 1], w.sy[n - 1], w.sf[n - 1]});
        w.dx = new double[dense.size()]; w.dy = new double[dense.size()]; w.df = new double[dense.size()];
        for (int i = 0; i < dense.size(); i++) { w.dx[i] = dense.get(i)[0]; w.dy[i] = dense.get(i)[1]; w.df[i] = dense.get(i)[2]; }
    }

    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) return;
        Iterator<Wave> it = ACTIVE.iterator();
        while (it.hasNext()) {
            Wave w = it.next();
            ServerPlayer owner = server.getPlayerList().getPlayer(w.owner);
            if (owner == null || owner.level() != w.level) { it.remove(); continue; }

            int sub = (int) Math.ceil(w.speed);               // steps of at most one block so nothing is skipped
            double stepLen = w.speed / sub;
            for (int i = 0; i < sub; i++) {
                w.front = w.front.add(w.dir.scale(stepLen));
                w.traveled += stepLen;
                if (BREAK_BLOCKS) breakBlocks(w, owner);
                damage(w, owner);
            }
            drawShape(w);

            if (w.traveled >= w.range) it.remove();
        }
    }

    public static void clear() { ACTIVE.clear(); }

    private static Vec3 point(Wave w, double x, double y, double f) {
        return w.front.add(w.right.scale(x)).add(w.up.scale(y)).add(w.dir.scale(f));
    }

    private static void breakBlocks(Wave w, ServerPlayer owner) {
        PlayerEnergy pe = PlayerEnergy.get(owner);
        boolean free = pe.unlimited();
        double available = free ? Double.MAX_VALUE : pe.energy() - w.breakDebt;
        Set<Long> seen = new HashSet<>();
        double spent = 0;
        double hearts = w.damage / 2.0;                                       // how hard this slash hits

        for (int i = 0; i < w.dx.length; i++) {
            BlockPos bp = BlockPos.containing(point(w, w.dx[i], w.dy[i], w.df[i]));
            if (!seen.add(bp.asLong())) continue;
            BlockState state = w.level.getBlockState(bp);
            if (state.isAir()) continue;
            if (!state.getFluidState().isEmpty()) continue;                  // the slash flies through water and lava
            float hardness = state.getDestroySpeed(w.level, bp);
            if (hardness < 0) continue;                                       // bedrock and other unbreakable blocks
            if (state.is(SoulbladeMod.SOUL_ANVIL)) continue;                  // never break the forge

            double needHearts = EnergyRules.BREAK_MIN_HEARTS + hardness * EnergyRules.BREAK_HEARTS_PER_HARDNESS;
            if (hearts < needHearts) continue;                                // not powerful enough to break this block

            double cost = EnergyRules.BREAK_BASE_COST + hardness * EnergyRules.BREAK_PER_HARDNESS;
            if (!free && spent + cost > available) continue;                  // not enough energy for this block
            if (w.level.destroyBlock(bp, DROP_BLOCKS, owner)) spent += cost;
        }

        if (!free && spent > 0) {
            w.breakDebt += spent;
            int whole = (int) w.breakDebt;
            if (whole > 0) {
                PlayerEnergy.spend(owner, whole);
                w.breakDebt -= whole;
            }
        }
    }

    private static void drawShape(Wave w) {
        CommandSourceStack src = Cmd.source(w.level, w.front);
        for (int i = 0; i < w.dx.length; i++) {
            Vec3 p = point(w, w.dx[i], w.dy[i], w.df[i]);
            // bright leading edge
            Cmd.goldDust(w.level, src, p.x, p.y, p.z, 1.0f, 0.90f, 0.35f, 2.0f, 4, 0.14);
            // the body of the ribbon, just behind it
            Vec3 q = p.subtract(w.dir.scale(0.45));
            Cmd.goldDust(w.level, src, q.x, q.y, q.z, 1.0f, 0.72f, 0.10f, 1.8f, 3, 0.20);
            // a fading trail
            if (i % 2 == 0) {
                Vec3 r = p.subtract(w.dir.scale(1.0));
                Cmd.goldDust(w.level, src, r.x, r.y, r.z, 0.85f, 0.55f, 0.05f, 1.4f, 2, 0.26);
            }
        }
    }

    private static double distToSegment(double px, double py, double ax, double ay, double bx, double by) {
        double vx = bx - ax, vy = by - ay;
        double len2 = vx * vx + vy * vy;
        double t = len2 < 1.0E-9 ? 0 : Math.max(0, Math.min(1, ((px - ax) * vx + (py - ay) * vy) / len2));
        return Math.hypot(px - (ax + vx * t), py - (ay + vy * t));
    }

    private static void damage(Wave w, ServerPlayer owner) {
        double reach = w.extent * 1.5 + 3.0;
        AABB box = new AABB(w.front, w.front).inflate(reach);
        for (LivingEntity e : w.level.getEntitiesOfClass(LivingEntity.class, box,
                t -> t != owner && t.isAlive() && !owner.isAlliedTo(t))) {
            if (w.hit.contains(e.getUUID())) continue;
            Vec3 to = e.getBoundingBox().getCenter().subtract(w.front);
            double along = to.dot(w.dir);
            if (along > 1.8 || along < -(w.extent * 0.4 + 1.5)) continue;
            double px = to.dot(w.right), py = to.dot(w.up);
            double tol = 1.2 + e.getBbWidth() / 2.0;
            boolean near = false;
            for (int i = 0; i < w.sx.length - 1 && !near; i++) {
                near = distToSegment(px, py, w.sx[i], w.sy[i], w.sx[i + 1], w.sy[i + 1]) <= tol;
            }
            if (!near) continue;

            w.hit.add(e.getUUID());
            e.hurtServer(w.level, w.level.damageSources().playerAttack(owner), w.damage);
            e.knockback(Math.min(2.5, 0.5 + w.damage * 0.03), -w.dir.x, -w.dir.z);
        }
    }
}
