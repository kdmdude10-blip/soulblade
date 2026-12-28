package com.soulblade;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
    }

    private static final Map<UUID, Mind> MINDS = new HashMap<>();
    private static final String[] JEALOUS = {
            "Hey. Eyes on me.", "Who is that? Should I be worried?", "I was here first, you know.",
            "You only need one companion. Me.", "Hmph. I bet they can't heal you like I can."
    };

    public static void clear() { MINDS.clear(); }

    public static void act(ServerPlayer p, Entity me, int t) {
        Mind m = MINDS.computeIfAbsent(p.getUUID(), k -> new Mind());
        double fromOwner = me.distanceTo(p);
        if (fromOwner > 18.0) { me.teleportTo(p.getX(), p.getY(), p.getZ()); m.goal = null; return; }
        if (t % 30 == 0) decide(p, me, m, t);

        if (fromOwner > 9.0) { m.follow = true; m.goal = null; }
        Vec3 target = m.follow ? (fromOwner > 2.5 ? p.position() : null) : m.goal;

        if (target == null || me.position().distanceTo(target) < 1.2) {
            if (t % 5 == 0) me.lookAt(EntityAnchorArgument.Anchor.EYES, p.getEyePosition());
            if (me instanceof Mob mob && t % 10 == 0) mob.getNavigation().stop();
            return;
        }
        double speed = fromOwner > 6.0 || p.isSprinting() ? 0.3 : 0.18;
        if (me instanceof Mob mob) {
            if (t % 5 == 0) mob.getNavigation().moveTo(target.x, target.y, target.z, speed * 7.0);
        } else {
            Vec3 way = new Vec3(target.x - me.getX(), 0, target.z - me.getZ());
            if (way.lengthSqr() < 1.0E-4) return;
            Vec3 step = way.normalize().scale(speed);
            me.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(target.x, me.getEyeY(), target.z));
            me.move(MoverType.SELF, new Vec3(step.x, me.horizontalCollision ? 0.5 : 0.0, step.z));
        }
    }

    private static void decide(ServerPlayer p, Entity me, Mind m, int t) {
        ServerLevel level = (ServerLevel) p.level();
        List<LivingEntity> near = level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(8.0),
                e -> e != p && e != me && e.isAlive());
        LivingEntity monster = null, rival = null;
        for (LivingEntity e : near) {
            EntityType<?> type = e.getType();
            if (type.getCategory() == MobCategory.MONSTER && type != EntityType.ENDERMAN
                    && type != EntityType.ZOMBIFIED_PIGLIN) {
                if (monster == null || e.distanceToSqr(p) < monster.distanceToSqr(p)) monster = e;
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
