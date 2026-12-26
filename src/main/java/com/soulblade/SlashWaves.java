package com.soulblade;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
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
 * The slash is a solid gold crescent in the shape you drew. It is built from thin gold blocks
 * (display entities) that glide forward on their own, so it looks like a real blade of light, not mist.
 * It breaks blocks it passes through (if it hits hard enough, and it costs energy), flies through water,
 * and hurts every creature it passes once.
 */
public final class SlashWaves {
    private SlashWaves() {}

    private static final boolean BREAK_BLOCKS = true;
    private static final String BLADE_BLOCK = "minecraft:gold_block";

    private static long nextId = 0;
    /** Energy each player still owes for broken blocks (less than 1), carried over between slashes. */
    private static final java.util.Map<UUID, Double> OWED = new java.util.HashMap<>();

    private static final class Wave {
        long id;
        int flightTicks;
        ServerLevel level;
        UUID owner;
        LivingEntity boss;            // set when the Swordmaster fired this one instead of a player
        Vec3 front, dir, right, up;
        double traveled, range, speed, extent;
        double size;                  // how big the drawn shape really is (half width/height in blocks)
        final Set<Long> checked = new HashSet<>();   // blocks already looked at
        float damage;
        double[] sx, sy, sf;          // the drawn shape in blocks: right, up, and forward offset
        double[] dx, dy, df;          // the same shape, filled in with extra points for breaking blocks
        final Set<UUID> hit = new HashSet<>();
    }

    private static final List<Wave> ACTIVE = new ArrayList<>();

    public static void spawn(ServerLevel level, ServerPlayer player, float damage, double range, double radius,
                             List<Integer> shape) {
        Wave w = new Wave();
        w.id = ++nextId;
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
        w.flightTicks = Math.max(1, Math.min(59, (int) Math.ceil(range / w.speed)));
        w.front = player.getEyePosition().add(w.dir.scale(1.5)).add(0, -0.3, 0);

        buildShape(w, shape, radius * 1.15);
        if (BREAK_BLOCKS) {                        // also catch blocks right in front of you
            Vec3 start = w.front;
            for (double back = 1.0; back >= 0; back -= 0.5) {
                w.front = start.subtract(w.dir.scale(back));
                breakBlocks(w, player);
            }
            w.front = start;
        }
        spawnBlade(w);
        ACTIVE.add(w);

        level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP,
                SoundSource.PLAYERS, 1.0f, 1.0f);
    }

    /** The boss version: hurts players only, never breaks blocks. */
    public static void spawnBoss(ServerLevel level, LivingEntity boss, Vec3 direction, float damage,
                                 double range, double radius, List<Integer> shape) {
        Wave w = new Wave();
        w.id = ++nextId;
        w.level = level;
        w.owner = boss.getUUID();
        w.boss = boss;
        w.dir = direction.normalize();
        Vec3 right = w.dir.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1.0E-4) right = new Vec3(1, 0, 0);
        w.right = right.normalize();
        w.up = w.right.cross(w.dir).normalize();
        w.range = range;
        w.damage = damage;
        w.speed = 0.9;                                   // slow enough to dodge
        w.flightTicks = Math.min(59, (int) Math.ceil(range / w.speed));
        w.front = boss.getEyePosition().add(w.dir.scale(1.5)).add(0, -0.3, 0);
        buildShape(w, shape, radius);
        spawnBlade(w);
        ACTIVE.add(w);
        level.playSound(null, boss.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1.5f, 0.7f);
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
        double size = 0.3;
        for (int i = 0; i < n; i++) size = Math.max(size, Math.max(Math.abs(w.sx[i]), Math.abs(w.sy[i])));
        w.size = size;
        double len = 0;
        for (int i = 1; i < n; i++) len += Math.hypot(w.sx[i] - w.sx[i - 1], w.sy[i] - w.sy[i - 1]);
        double spacing = Math.max(0.3, len / 250.0);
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

    // ------------------------------------------------------------------ the visible blade

    private static Vec3 rel(Wave w, int i) {
        return w.right.scale(w.sx[i]).add(w.up.scale(w.sy[i])).add(w.dir.scale(w.sf[i]));
    }

    /** Rotation (as a quaternion x,y,z,w) whose columns are the three given axes. */
    private static double[] quat(Vec3 x, Vec3 y, Vec3 z) {
        double m00 = x.x, m10 = x.y, m20 = x.z, m01 = y.x, m11 = y.y, m21 = y.z, m02 = z.x, m12 = z.y, m22 = z.z;
        double tr = m00 + m11 + m22, qw, qx, qy, qz;
        if (tr > 0) {
            double s = Math.sqrt(tr + 1.0) * 2;
            qw = 0.25 * s; qx = (m21 - m12) / s; qy = (m02 - m20) / s; qz = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = Math.sqrt(1.0 + m00 - m11 - m22) * 2;
            qw = (m21 - m12) / s; qx = 0.25 * s; qy = (m01 + m10) / s; qz = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = Math.sqrt(1.0 + m11 - m00 - m22) * 2;
            qw = (m02 - m20) / s; qx = (m01 + m10) / s; qy = 0.25 * s; qz = (m12 + m21) / s;
        } else {
            double s = Math.sqrt(1.0 + m22 - m00 - m11) * 2;
            qw = (m10 - m01) / s; qx = (m02 + m20) / s; qy = (m12 + m21) / s; qz = 0.25 * s;
        }
        return new double[]{qx, qy, qz, qw};
    }

    private static boolean itemBladeWorks = true;

    /**
     * Builds the blade out of two layers of custom-textured pieces along the line you drew:
     * a gold shell that glows brighter toward the front, and a white-hot core inside it.
     * Thickest in the middle, thin at the tips. Then all pieces are told to glide forward together.
     */
    private static void spawnBlade(Wave w) {
        CommandSourceStack src = Cmd.source(w.level, w.front);
        String tag = "sbw" + w.id;
        int n = w.sx.length;
        double f = Math.max(0.12, Math.min(2.0, w.size / 4.0));   // small drawings get a thin blade

        // pick points along the drawing so there are never more than about 28 pieces (keeps it smooth, not laggy)
        double total = 0;
        for (int i = 1; i < n; i++) total += rel(w, i).distanceTo(rel(w, i - 1));
        double minSeg = Math.max(0.08, total / 28.0);
        List<Vec3> pts = new ArrayList<>();
        pts.add(rel(w, 0));
        double acc = 0;
        for (int i = 1; i < n; i++) {
            acc += rel(w, i).distanceTo(rel(w, i - 1));
            if (acc >= minSeg || i == n - 1) { pts.add(rel(w, i)); acc = 0; }
        }

        for (int k = 0; k < pts.size() - 1; k++) {
            Vec3 a = pts.get(k), b = pts.get(k + 1);
            Vec3 seg = b.subtract(a);
            double len = seg.length();
            if (len < 0.02) continue;
            Vec3 s = seg.scale(1.0 / len);
            Vec3 nrm = w.dir.cross(s);
            if (nrm.lengthSqr() < 1.0E-6) continue;
            nrm = nrm.normalize();
            Vec3 d = s.cross(nrm).normalize();

            double bell = Math.sin(Math.PI * (k + 0.5) / (pts.size() - 1));
            double thick = (0.20 + 0.55 * bell) * f;        // how thick the band is
            double depth = (0.6 + 1.0 * bell) * f;          // how far it trails back
            double length = len + thick * 0.6;              // a little overlap so there are no gaps
            Vec3 mid = a.add(b).scale(0.5);

            piece(w, src, tag, mid, s, nrm, d, length, thick, depth, false);
            piece(w, src, tag, mid.add(d.scale(0.12 * depth)), s, nrm, d, length * 0.94, thick * 0.42, depth * 0.55, true);
        }

        // one teleport for all the pieces; "teleport_duration" makes them glide smoothly instead of jumping
        Vec3 travel = w.dir.scale(w.range);
        Cmd.exec(w.level, src, String.format(Locale.ROOT,
                "execute as @e[tag=%s] at @s run tp @s ~%.3f ~%.3f ~%.3f", tag, travel.x, travel.y, travel.z));
    }

    /** One piece of the blade. Uses our own textured model; if the game rejects that, falls back to plain gold blocks. */
    private static void piece(Wave w, CommandSourceStack src, String tag, Vec3 mid, Vec3 s, Vec3 nrm, Vec3 d,
                              double length, double thick, double depth, boolean core) {
        double[] q = quat(s, nrm, d);
        if (itemBladeWorks) {
            String model = core ? "soulblade:slash_core" : "soulblade:slash_shell";
            String cmd = String.format(Locale.ROOT,
                    "summon minecraft:item_display %.3f %.3f %.3f {item:{id:\"minecraft:paper\",count:1,"
                            + "components:{\"minecraft:item_model\":\"%s\"}},item_display:\"none\","
                            + "brightness:{sky:15,block:15},teleport_duration:%d,Tags:[\"sb_wave\",\"%s\"],"
                            + "transformation:{left_rotation:[%.5ff,%.5ff,%.5ff,%.5ff],right_rotation:[0f,0f,0f,1f],"
                            + "translation:[%.4ff,%.4ff,%.4ff],scale:[%.4ff,%.4ff,%.4ff]}}",
                    w.front.x, w.front.y, w.front.z, model, w.flightTicks, tag,
                    q[0], q[1], q[2], q[3], mid.x, mid.y, mid.z, length, thick, depth);
            if (Cmd.exec(w.level, src, cmd) > 0) return;
            itemBladeWorks = false;
        }
        if (core) return;
        // fallback: plain gold blocks (a block's corner is its origin, so shift by half the size)
        Vec3 off = s.scale(0.5 * length).add(nrm.scale(0.5 * thick)).add(d.scale(0.5 * depth));
        Vec3 tr = mid.subtract(off);
        String cmd = String.format(Locale.ROOT,
                "summon minecraft:block_display %.3f %.3f %.3f {block_state:{Name:\"%s\"},"
                        + "brightness:{sky:15,block:15},teleport_duration:%d,Tags:[\"sb_wave\",\"%s\"],"
                        + "transformation:{left_rotation:[%.5ff,%.5ff,%.5ff,%.5ff],right_rotation:[0f,0f,0f,1f],"
                        + "translation:[%.4ff,%.4ff,%.4ff],scale:[%.4ff,%.4ff,%.4ff]}}",
                w.front.x, w.front.y, w.front.z, BLADE_BLOCK, w.flightTicks, tag,
                q[0], q[1], q[2], q[3], tr.x, tr.y, tr.z, length, thick, depth);
        Cmd.exec(w.level, src, cmd);
    }

    private static void removeBlade(Wave w) {
        Cmd.run(w.level, w.front, "kill @e[tag=sbw" + w.id + "]");
    }

    // ------------------------------------------------------------------ flying, breaking, hurting

    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) return;
        Iterator<Wave> it = ACTIVE.iterator();
        while (it.hasNext()) {
            Wave w = it.next();
            ServerPlayer owner = w.boss == null ? server.getPlayerList().getPlayer(w.owner) : null;
            LivingEntity attacker = w.boss != null ? w.boss : owner;
            if (attacker == null || !attacker.isAlive() || attacker.level() != w.level) { removeBlade(w); it.remove(); continue; }

            int sub = (int) Math.ceil(w.speed / 0.5);         // half-block steps so nothing is skipped
            double stepLen = w.speed / sub;
            for (int i = 0; i < sub; i++) {
                w.front = w.front.add(w.dir.scale(stepLen));
                w.traveled += stepLen;
                if (BREAK_BLOCKS && owner != null) breakBlocks(w, owner);
                damage(w, attacker);
            }
            sparkle(w);

            if (w.traveled >= w.range) { removeBlade(w); it.remove(); }
        }
    }

    /** Called when the server stops so no blades are left floating in the world. */
    public static void clear() {
        for (Wave w : ACTIVE) removeBlade(w);
        ACTIVE.clear();
    }

    private static Vec3 point(Wave w, double x, double y, double f) {
        return w.front.add(w.right.scale(x)).add(w.up.scale(y)).add(w.dir.scale(f));
    }

    private static void sparkle(Wave w) {
        int every = Math.max(4, w.dx.length / 16);
        for (int i = 0; i < w.dx.length; i += every) {
            Vec3 p = point(w, w.dx[i], w.dy[i], w.df[i]);
            w.level.sendParticles(ParticleTypes.WAX_ON, p.x, p.y, p.z, 1, 0.12, 0.12, 0.12, 0.0);
        }
    }

    private static void breakBlocks(Wave w, ServerPlayer owner) {
        PlayerEnergy pe = PlayerEnergy.get(owner);
        boolean free = pe.unlimited();
        double available = free ? Double.MAX_VALUE : pe.energy() - OWED.getOrDefault(w.owner, 0.0);
        double spent = 0;
        double hearts = w.damage / 2.0;                                       // how hard this slash hits
        if (hearts < EnergyRules.BREAK_MIN_HEARTS) return;
        // the blade has some thickness: break every block that any part of it touches
        double h = Math.max(0.3, Math.min(0.65, 0.2 * w.size));

        for (int i = 0; i < w.dx.length; i++) {
            Vec3 p = point(w, w.dx[i], w.dy[i], w.df[i]);
            for (int bx = (int) Math.floor(p.x - h); bx <= (int) Math.floor(p.x + h); bx++) {
                for (int by = (int) Math.floor(p.y - h); by <= (int) Math.floor(p.y + h); by++) {
                    for (int bz = (int) Math.floor(p.z - h); bz <= (int) Math.floor(p.z + h); bz++) {
                        BlockPos bp = new BlockPos(bx, by, bz);
                        if (!w.checked.add(bp.asLong())) continue;                    // each block is handled once
                        BlockState state = w.level.getBlockState(bp);
                        if (state.isAir()) { w.checked.remove(bp.asLong()); continue; }
                        if (!state.getFluidState().isEmpty()) continue;               // the slash flies through water and lava
                        float hardness = state.getDestroySpeed(w.level, bp);
                        if (hardness < 0) continue;                                   // bedrock and other unbreakable blocks
                        if (state.is(SoulbladeMod.SOUL_ANVIL)) continue;              // never break the forge
                        if (hearts < EnergyRules.BREAK_MIN_HEARTS + hardness * EnergyRules.BREAK_HEARTS_PER_HARDNESS) continue;

                        double cost = hardness >= EnergyRules.TOUGH_HARDNESS ? EnergyRules.BREAK_COST_TOUGH : EnergyRules.BREAK_COST;
                        if (!free && spent + cost > available) continue;              // not enough energy for this block

                        // only 5% drop; the rest vanish quietly, which also keeps big cuts from lagging
                        boolean broke = w.level.getRandom().nextFloat() < EnergyRules.BLOCK_DROP_CHANCE
                                ? w.level.destroyBlock(bp, true, owner)
                                : w.level.removeBlock(bp, false);
                        if (broke) spent += cost;
                    }
                }
            }
        }

        if (!free && spent > 0) {
            double owed = OWED.getOrDefault(w.owner, 0.0) + spent;
            int whole = (int) (owed + 1.0E-9);
            if (whole > 0) PlayerEnergy.spend(owner, whole);
            OWED.put(w.owner, Math.max(0.0, owed - whole));
        }
    }

    private static double distToSegment(double px, double py, double ax, double ay, double bx, double by) {
        double vx = bx - ax, vy = by - ay;
        double len2 = vx * vx + vy * vy;
        double t = len2 < 1.0E-9 ? 0 : Math.max(0, Math.min(1, ((px - ax) * vx + (py - ay) * vy) / len2));
        return Math.hypot(px - (ax + vx * t), py - (ay + vy * t));
    }

    private static void damage(Wave w, LivingEntity attacker) {
        double reach = w.extent * 1.5 + 3.0;
        AABB box = new AABB(w.front, w.front).inflate(reach);
        for (LivingEntity e : w.level.getEntitiesOfClass(LivingEntity.class, box,
                t -> t != attacker && t.isAlive() && !attacker.isAlliedTo(t)
                        && (w.boss == null || t instanceof ServerPlayer))) {
            if (w.hit.contains(e.getUUID())) continue;
            Vec3 to = e.getBoundingBox().getCenter().subtract(w.front);
            double along = to.dot(w.dir);
            if (along > 1.8 || along < -(w.extent * 0.4 + 1.5)) continue;
            double px = to.dot(w.right), py = to.dot(w.up);
            double tol = Math.max(0.5, Math.min(1.2, w.size * 0.6)) + e.getBbWidth() / 2.0;
            boolean near = false;
            for (int i = 0; i < w.sx.length - 1 && !near; i++) {
                near = distToSegment(px, py, w.sx[i], w.sy[i], w.sx[i + 1], w.sy[i + 1]) <= tol;
            }
            if (!near) continue;

            w.hit.add(e.getUUID());
            e.hurtServer(w.level, attacker instanceof ServerPlayer sp
                    ? w.level.damageSources().playerAttack(sp)
                    : w.level.damageSources().mobAttack(attacker), w.damage);
            e.knockback(Math.min(2.5, 0.5 + w.damage * 0.03), -w.dir.x, -w.dir.z);
        }
    }
}
