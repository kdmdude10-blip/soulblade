package com.soulblade;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * The Ashen Swordmaster: a boss that hunts players and fights with sword slashes.
 * It is a wither skeleton wearing the black kimono and carrying the greatsword, with its own attack brain here.
 *  - winds up (you see sparks and hear a chime), then fires a slash at you: upright, sideways or diagonal
 *  - below half health: angrier, attacks faster, throws crossed "X" slashes and flash-steps behind you
 */
public final class BossFight {
    private BossFight() {}

    public static final String NAME = "The Ashen Swordmaster";

    // ---- tune the fight here ----
    public static final int HEALTH = 300;                 // 150 hearts
    public static final float SLASH_DAMAGE = 10.0f;       // 5 hearts before armour
    public static final float ANGRY_SLASH_DAMAGE = 14.0f;
    public static final int WINDUP_TICKS = 20;            // 1 second warning
    public static final int SLASH_EVERY = 80;
    public static final int ANGRY_SLASH_EVERY = 50;
    public static final int STEP_EVERY = 160;

    private static final class Boss {
        Mob mob;
        ServerBossEvent bar;
        int attackTimer = 60, windup = 0, stepTimer = STEP_EVERY;
        boolean angry = false;
    }

    private static final Map<UUID, Boss> BOSSES = new HashMap<>();

    private static boolean isBoss(Entity e) {
        return e.getType() == EntityType.WITHER_SKELETON && e.hasCustomName() && NAME.equals(e.getName().getString());
    }

    /** Summons the boss. Returns false if one is already alive in this world or the summon failed. */
    public static boolean summon(ServerLevel level, Vec3 at) {
        for (Entity e : level.getAllEntities()) {
            if (isBoss(e) && e.isAlive()) return false;
        }
        String cmd = String.format(Locale.ROOT,
                "summon minecraft:wither_skeleton %.2f %.2f %.2f {CustomName:\"%s\",CustomNameVisible:1b,"
                        + "PersistenceRequired:1b,Health:%df,"
                        + "equipment:{mainhand:{id:\"soulblade:soul_greatsword\",count:1},"
                        + "chest:{id:\"soulblade:black_kimono\",count:1},legs:{id:\"soulblade:black_hakama\",count:1}},"
                        + "drop_chances:{mainhand:0f,chest:0f,legs:0f},"
                        + "attributes:[{id:\"minecraft:max_health\",base:%d},{id:\"minecraft:movement_speed\",base:0.3},"
                        + "{id:\"minecraft:attack_damage\",base:8},{id:\"minecraft:knockback_resistance\",base:0.85},"
                        + "{id:\"minecraft:follow_range\",base:40},{id:\"minecraft:scale\",base:1.2}]}",
                at.x, at.y, at.z, NAME, HEALTH, HEALTH);
        if (Cmd.run(level, at, cmd) <= 0) return false;
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, at.x, at.y + 1.2, at.z, 80, 0.6, 1.2, 0.6, 0.08);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.7f, 1.3f);
        return true;
    }

    public static void removeAll(ServerLevel level) {
        List<Entity> found = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (isBoss(e)) found.add(e);
        for (Entity e : found) e.discard();
    }

    public static void clear() {
        for (Boss b : BOSSES.values()) b.bar.removeAllPlayers();
        BOSSES.clear();
    }

    public static void tick(MinecraftServer server) {
        // look for bosses once a second (also finds them again after a restart)
        if (server.getTickCount() % 20 == 0) {
            for (ServerLevel level : server.getAllLevels()) {
                for (Entity e : level.getAllEntities()) {
                    if (e instanceof Mob mob && isBoss(e) && e.isAlive() && !BOSSES.containsKey(e.getUUID())) {
                        Boss b = new Boss();
                        b.mob = mob;
                        b.bar = new ServerBossEvent(Component.literal(NAME).withStyle(ChatFormatting.DARK_RED),
                                BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
                        BOSSES.put(e.getUUID(), b);
                    }
                }
            }
        }

        BOSSES.values().removeIf(b -> {
            if (b.mob.isRemoved() || !b.mob.isAlive()) {
                b.bar.removeAllPlayers();
                return true;
            }
            think(b);
            return false;
        });
    }

    private static void think(Boss b) {
        Mob mob = b.mob;
        ServerLevel level = (ServerLevel) mob.level();
        b.bar.setProgress(Math.max(0.0f, Math.min(1.0f, mob.getHealth() / mob.getMaxHealth())));

        // who sees the health bar, and who to hunt (the closest survival player)
        ServerPlayer target = null;
        double best = 40.0 * 40.0;
        for (ServerPlayer p : level.players()) {
            double d = p.distanceToSqr(mob);
            if (d < 48.0 * 48.0) b.bar.addPlayer(p);
            else b.bar.removePlayer(p);
            if (!p.isCreative() && !p.isSpectator() && p.isAlive() && d < best) { best = d; target = p; }
        }
        if (target == null) { b.windup = 0; return; }
        mob.setTarget(target);
        double distance = Math.sqrt(best);

        if (!b.angry && mob.getHealth() < mob.getMaxHealth() / 2.0f) {
            b.angry = true;
            level.playSound(null, mob.blockPosition(), SoundEvents.WITHER_AMBIENT, SoundSource.HOSTILE, 1.5f, 0.6f);
            for (ServerPlayer p : level.players()) {
                if (p.distanceToSqr(mob) < 48.0 * 48.0) {
                    p.displayClientMessage(Component.literal("The Swordmaster's rage awakens!")
                            .withStyle(ChatFormatting.RED), true);
                }
            }
        }
        if (b.angry && level.getServer().getTickCount() % 4 == 0) {
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, mob.getX(), mob.getY() + 1.2, mob.getZ(),
                    2, 0.35, 0.8, 0.35, 0.01);
        }

        // flash step behind the player (angry only)
        if (b.angry && b.windup == 0 && --b.stepTimer <= 0) {
            b.stepTimer = STEP_EVERY;
            Vec3 look = target.getLookAngle();
            Vec3 flat = new Vec3(look.x, 0, look.z).normalize();
            Vec3 to = target.position().subtract(flat.scale(3.0));
            Vec3 move = to.subtract(mob.position());
            if (level.noCollision(mob, mob.getBoundingBox().move(move))) {
                level.sendParticles(ParticleTypes.LARGE_SMOKE, mob.getX(), mob.getY() + 1, mob.getZ(), 20, 0.3, 0.8, 0.3, 0.02);
                mob.teleportTo(to.x, to.y, to.z);
                level.playSound(null, mob.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0f, 1.5f);
                b.attackTimer = Math.min(b.attackTimer, 10);
            }
        }

        // slash attack: wind up, then fire
        if (b.windup > 0) {
            mob.getNavigation().stop();
            mob.getLookControl().setLookAt(target);
            level.sendParticles(ParticleTypes.WAX_ON, mob.getX(), mob.getY() + 1.6, mob.getZ(), 4, 0.6, 0.8, 0.6, 0.0);
            if (--b.windup == 0) attack(b, level, target);
        } else if (--b.attackTimer <= 0 && distance > 3.0 && distance < 26.0 && mob.hasLineOfSight(target)) {
            b.windup = WINDUP_TICKS;
            level.playSound(null, mob.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 2.0f, 0.6f);
        }
    }

    private static void attack(Boss b, ServerLevel level, ServerPlayer target) {
        Mob mob = b.mob;
        Vec3 dir = target.getBoundingBox().getCenter().subtract(mob.getEyePosition()).normalize();
        float damage = b.angry ? ANGRY_SLASH_DAMAGE : SLASH_DAMAGE;
        if (b.angry && mob.getRandom().nextBoolean()) {           // crossed slashes
            SlashWaves.spawnBoss(level, mob, dir, damage, 28.0, 2.8, crescent(45));
            SlashWaves.spawnBoss(level, mob, dir, damage, 28.0, 2.8, crescent(-45));
        } else {
            int[] angles = {0, 90, 45, -45};
            SlashWaves.spawnBoss(level, mob, dir, damage, 28.0, 3.0, crescent(angles[mob.getRandom().nextInt(angles.length)]));
        }
        mob.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        b.attackTimer = b.angry ? ANGRY_SLASH_EVERY : SLASH_EVERY;
    }

    /** A curved crescent shape, turned to the given angle (0 = upright, 90 = sideways). */
    private static List<Integer> crescent(double degrees) {
        double turn = Math.toRadians(degrees);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            double a = Math.toRadians(-70 + 140.0 * i / 15.0);
            double x = (Math.cos(a) - 0.7) * 80.0, y = Math.sin(a) * 100.0;
            out.add((int) Math.round(x * Math.cos(turn) - y * Math.sin(turn)));
            out.add((int) Math.round(x * Math.sin(turn) + y * Math.cos(turn)));
        }
        return out;
    }

    /** Rewards for whoever took the boss down. */
    public static void onDeath(LivingEntity entity, Entity killer) {
        if (!isBoss(entity) || !(entity.level() instanceof ServerLevel level)) return;
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(entity) > 48.0 * 48.0) continue;
            PlayerEnergy.add(p, 100);
            p.sendSystemMessage(Component.literal(NAME + " has fallen. +100 energy.").withStyle(ChatFormatting.GOLD));
        }
        if (killer instanceof ServerPlayer p) {
            give(p, new ItemStack(Items.NETHER_STAR));
            give(p, new ItemStack(SoulbladeMod.ENERGY_STEEL));
            give(p, new ItemStack(SoulbladeMod.ENERGY_HANDLE));
            give(p, new ItemStack(Items.GOLDEN_APPLE, 3));
        }
    }

    private static void give(ServerPlayer p, ItemStack stack) {
        if (!p.getInventory().add(stack)) p.drop(stack, false);
    }
}
