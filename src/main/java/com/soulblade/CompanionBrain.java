package com.soulblade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

/**
 * What she decides to do by herself (no internet needed): chase monsters that come near you, step between you
 * and "rivals" (villagers, pets, other players), wander around when you're idle, and otherwise stick close.
 */
public final class CompanionBrain {
    private CompanionBrain() {}

    private static final class Mind {
        Vec3 goal;             // where she wants to go, or null to follow / stand
        boolean follow = true;
        int nextJealousLine;
        Vec3 order;            // a place you told her to go
        int orderUntil;
        LivingEntity prey;     // a monster you told her to attack
        int flashReady;        // tick when she can flash step again
        boolean canBreak = true;
        List<BlockPos> path = new ArrayList<>();
        int pathAge, mining, stuck, nextWarning;
        Vec3 lastPos = Vec3.ZERO;
    }

    private static final Map<UUID, Mind> MINDS = new HashMap<>();
    private static final String[] JEALOUS = {
            "Hey. Eyes on me.", "Who is that? Should I be worried?", "I was here first, you know.",
            "You only need one companion. Me.", "Hmph. I bet they can't heal you like I can."
    };

    public static void clear() { MINDS.clear(); }

    /** Understands spoken orders. Works without the AI. Returns her reply, or null if it wasn't an order. */
    public static String command(ServerPlayer p, Entity me, String said) {
        Mind m = MINDS.computeIfAbsent(p.getUUID(), k -> new Mind());
        int now = p.level().getServer().getTickCount();
        if (said.contains(" stop breaking ") || said.contains(" don t break ") || said.contains(" no breaking ")) {
            m.canBreak = false;
            m.path.clear();
            return "Okay, I'll walk around things.";
        }
        if (said.contains(" you can break ") || said.contains(" break blocks ")) {
            m.canBreak = true;
            return "Good. Nothing's keeping me from you.";
        }
        boolean flash = said.contains(" flash ");
        if (flash && !said.contains(" north ") && !said.contains(" south ") && !said.contains(" east ")
                && !said.contains(" west ") && !said.contains(" there ")) {
            m.order = null;
            flashStep(me, p.position(), m, now);                  // flash back to you
            return "Right here!";
        }
        boolean move = flash || said.contains(" sprint ") || said.contains(" dash ") || said.contains(" go ") || said.contains(" run ") || said.contains(" walk ") || said.contains(" move ");

        if (said.contains(" attack ") || said.contains(" kill ") || said.contains(" fight ")) {
            m.prey = null;
            for (LivingEntity e : ((ServerLevel) p.level()).getEntitiesOfClass(LivingEntity.class,
                    p.getBoundingBox().inflate(20.0), e -> e.isAlive() && e.getType().getCategory() == MobCategory.MONSTER)) {
                if (m.prey == null || e.distanceToSqr(p) < m.prey.distanceToSqr(p)) m.prey = e;
            }
            if (m.prey == null) return "I don't see any monsters.";
            m.order = m.prey.position();
            m.orderUntil = now + 300;
            return "Leave it to me!";
        }
        if (!move) {
            if (said.contains(" stay ") || said.contains(" wait ") || said.contains(" follow ") || said.contains(" come ")) {
                m.order = null;
                m.prey = null;
            }
            return null;
        }
        int blocks = 10;
        for (String word : said.trim().split(" ")) {
            if (word.matches("\\d{1,3}")) blocks = Math.min(30, Integer.parseInt(word));
        }
        Vec3 way = said.contains(" north ") ? new Vec3(0, 0, -1) : said.contains(" south ") ? new Vec3(0, 0, 1)
                : said.contains(" east ") ? new Vec3(1, 0, 0) : said.contains(" west ") ? new Vec3(-1, 0, 0) : null;
        if (way != null) m.order = me.position().add(way.scale(blocks));
        else if (said.contains(" there ")) m.order = p.pick(30.0, 0.0f, false).getLocation();
        else return null;
        m.prey = null;
        m.orderUntil = now + 300;
        if (flash) flashStep(me, m.order, m, now);
        return "On my way!";
    }

    /** A quick dash of up to 8 blocks toward the target; stops at walls. 3 second cooldown. */
    private static void flashStep(Entity me, Vec3 target, Mind m, int now) {
        if (now < m.flashReady) return;
        ServerLevel level = (ServerLevel) me.level();
        Vec3 flat = new Vec3(target.x - me.getX(), 0, target.z - me.getZ());
        double wanted = Math.min(8.0, flat.length() - 1.0);
        if (wanted < 2.0) return;
        flat = flat.normalize();
        Vec3 move = Vec3.ZERO;
        for (double d = 0.5; d <= wanted; d += 0.5) {
            Vec3 next = new Vec3(flat.x * d, move.y, flat.z * d);
            if (level.noCollision(me, me.getBoundingBox().move(next))) move = next;
            else if (level.noCollision(me, me.getBoundingBox().move(next.add(0, 1.0, 0)))) move = next.add(0, 1.0, 0);
            else break;
        }
        if (move.horizontalDistance() < 1.0) return;
        Vec3 to = me.position().add(move);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, me.getX(), me.getY() + 1.0, me.getZ(), 15, 0.3, 0.7, 0.3, 0.02);
        me.teleportTo(to.x, to.y, to.z);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, to.x, to.y + 1.0, to.z, 10, 0.3, 0.7, 0.3, 0.02);
        level.playSound(null, me.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.6f, 1.7f);
        m.flashReady = now + 60;
    }

    private static void step(Entity me, Vec3 target, double speed, int t, Mind m) {
        me.setSprinting(speed > 0.25);
        if (me instanceof Mob mob) {
            if (t % 5 == 0) mob.getNavigation().moveTo(target.x, target.y, target.z, speed * 7.0);
            return;
        }
        ServerLevel level = (ServerLevel) me.level();
        BlockPos here = me.blockPosition();
        // she may only dig to reach you or a place you sent her, never while wandering
        boolean dig = m.canBreak && (m.follow || m.order != null);
        if (--m.pathAge <= 0 || m.path.isEmpty()) {          // plan the route again
            m.path = CompanionPath.find(level, here, BlockPos.containing(target), dig);
            m.pathAge = 30;
        }
        while (!m.path.isEmpty()) {
            BlockPos n = m.path.get(0);
            if (Math.hypot(n.getX() + 0.5 - me.getX(), n.getZ() + 0.5 - me.getZ()) < 0.45
                    && Math.abs(n.getY() - me.getY()) < 1.0) m.path.remove(0);
            else break;
        }
        BlockPos next = m.path.isEmpty() ? BlockPos.containing(target) : m.path.get(0);

        // something in the way on the chosen route: dig it out (it grows back later)
        if (dig && !m.path.isEmpty()) {
            List<BlockPos> cells = new ArrayList<>(List.of(next.above(), next));
            if (next.getY() > here.getY()) cells.add(0, here.above(2));
            for (BlockPos cell : cells) {
                if (cell.distSqr(here) > 9 || !CompanionPath.breakable(level, cell)) continue;
                BlockState state = level.getBlockState(cell);
                if (state.getCollisionShape(level, cell).isEmpty()) continue;
                me.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(cell));
                if (m.mining % 4 == 0 && me instanceof LivingEntity living) {
                    living.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                }
                if (++m.mining >= 8) {
                    if (level.removeBlock(cell, false)) BlockRegen.add(level, cell, state);
                    level.levelEvent(2001, cell, net.minecraft.world.level.block.Block.getId(state));
                    m.mining = 0;
                }
                return;
            }
        }
        m.mining = 0;

        Vec3 way = new Vec3(next.getX() + 0.5 - me.getX(), 0, next.getZ() + 0.5 - me.getZ());
        if (way.lengthSqr() < 1.0E-4) return;
        Vec3 s = way.normalize().scale(Math.min(speed, way.length()));
        boolean climb = next.getY() > me.getY() + 0.1 || me.horizontalCollision || me.isInWater();   // hop
        me.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(next.getX() + 0.5, me.getEyeY(), next.getZ() + 0.5));
        me.move(MoverType.SELF, new Vec3(s.x, climb ? 0.45 : 0.0, s.z));

        // not getting anywhere? flash past it, and plan again
        if (t % 20 == 0) {
            m.stuck = me.position().distanceToSqr(m.lastPos) < 0.25 ? m.stuck + 1 : 0;
            m.lastPos = me.position();
            if (m.stuck >= 2) {
                m.stuck = 0;
                m.path.clear();
                flashStep(me, target, m, t);
            }
        }
    }

    public static void act(ServerPlayer p, Entity me, int t) {
        Mind m = MINDS.computeIfAbsent(p.getUUID(), k -> new Mind());
        double fromOwner = me.distanceTo(p);
        if (m.order != null) {                       // doing what you told her
            if (m.prey != null && m.prey.isAlive()) m.order = m.prey.position();
            Vec3 flat = new Vec3(m.order.x - me.getX(), 0, m.order.z - me.getZ());
            boolean preyDead = m.prey != null && !m.prey.isAlive();
            if (fromOwner > 45.0 || preyDead || t >= m.orderUntil) { m.order = null; m.prey = null; return; }
            if (flat.length() < 1.5) {
                if (m.prey == null) {
                    m.order = null;
                    Companion.setStay(p, true);
                    Companion.say(p, "I'm here. Say my name and \"follow\" to call me back.");
                }
                return;
            }
            if (flat.length() > 9.0) flashStep(me, m.order, m, t);
            step(me, m.order, 0.42, t, m);
            return;
        }
        if (fromOwner > 18.0) { me.teleportTo(p.getX(), p.getY(), p.getZ()); m.goal = null; return; }
        if (t % 30 == 0) decide(p, me, m, t);

        if (fromOwner > 9.0) { m.follow = true; m.goal = null; }
        Vec3 target = m.follow ? (fromOwner > 2.5 ? p.position() : null) : m.goal;

        if (target == null || me.position().distanceTo(target) < 1.2) {
            if (t % 5 == 0) me.lookAt(EntityAnchorArgument.Anchor.EYES, p.getEyePosition());
            me.setSprinting(false);
            if (me instanceof Mob mob && t % 10 == 0) mob.getNavigation().stop();
            return;
        }
        if (me.position().distanceTo(target) > 10.0) flashStep(me, target, m, t);
        double speed = fromOwner > 6.0 || p.isSprinting() ? 0.4 : 0.18;   // sprints to keep up
        step(me, target, speed, t, m);
    }

    private static double danger(LivingEntity e, ServerPlayer p) {
        double score = e.distanceToSqr(p);
        if (e instanceof Mob mm && mm.getTarget() == p) score -= 1000;
        if (e.getType() == EntityType.CREEPER) score -= 500;
        return score;
    }

    private static void decide(ServerPlayer p, Entity me, Mind m, int t) {
        ServerLevel level = (ServerLevel) p.level();
        List<LivingEntity> near = level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(8.0),
                e -> e != p && e != me && e.isAlive());
        LivingEntity monster = null, rival = null;
        for (LivingEntity e : near) {
            EntityType<?> type = e.getType();
            boolean hunting = e instanceof Mob mm && mm.getTarget() == p;
            if (type.getCategory() == MobCategory.MONSTER
                    && (hunting || (type != EntityType.ENDERMAN && type != EntityType.ZOMBIFIED_PIGLIN))) {
                // things attacking you come first, then creepers, then whatever is closest
                if (monster == null || danger(e, p) < danger(monster, p)) monster = e;
                if (type == EntityType.CREEPER && t >= m.nextWarning) {
                    Companion.say(p, "Creeper! Get back, I've got it!");
                    m.nextWarning = t + 400;
                }
            } else if ((e instanceof ServerPlayer || type == EntityType.VILLAGER || type == EntityType.WOLF
                    || type == EntityType.CAT) && e.distanceToSqr(p) < 16.0) {
                rival = e;
            }
        }
        m.follow = false;
        m.goal = null;
        if (monster != null) {                       // protect you
            m.goal = monster.position();
        } else if (me.distanceTo(p) > 5.0) {
            m.follow = true;
        } else if (rival != null) {                  // get in between
            m.goal = p.position().add(rival.position().subtract(p.position()).scale(0.5));
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER, me.getX(), me.getY() + 2.0, me.getZ(), 3, 0.3, 0.2, 0.3, 0.0);
            if (t >= m.nextJealousLine) {
                Companion.say(p, JEALOUS[ThreadLocalRandom.current().nextInt(JEALOUS.length)]);
                m.nextJealousLine = t + 1200;        // at most once a minute
            }
        } else if (ThreadLocalRandom.current().nextInt(3) == 0) {   // explore a little
            ThreadLocalRandom r = ThreadLocalRandom.current();
            m.goal = p.position().add(r.nextDouble(-4, 4), 0, r.nextDouble(-4, 4));
        } else {
            m.follow = true;
        }
    }
}
