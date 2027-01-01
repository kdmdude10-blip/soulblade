package com.soulblade;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.Vec3;

/**
 * Your spirit companion (an allay carrying the healing sword). It follows you, heals you,
 * and answers when you say its name in chat. The answers live in config/soulblade-companion.txt,
 * which you can edit while the game is running.
 */
public final class Companion {
    private Companion() {}

    public static final float HEAL_HEARTS = 2.0f;      // hearts per automatic heal
    public static final int HEAL_EVERY = 100;          // at most once every 5 seconds

    private static final String TAG_NAME = " (Spirit)";

    /** Empty = no companion. Otherwise the id of your companion. */
    public static final AttachmentType<String> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "companion"),
            builder -> builder.persistent(Codec.STRING).copyOnDeath().initializer(() -> ""));

    private static final Set<UUID> STAYING = new HashSet<>();
    private static final Map<UUID, Integer> NEXT_HEAL = new HashMap<>();
    private static final Map<UUID, String> REPLIES = new HashMap<>();   // said on the next tick, after your message

    // ------------------------------------------------------------------ summoning

    public static void summon(ServerPlayer p) {
        dismiss(p);
        UUID id = UUID.randomUUID();
        long a = id.getMostSignificantBits(), b = id.getLeastSignificantBits();
        String who = name().replace("\"", "") + TAG_NAME;
        String common = String.format(Locale.ROOT,
                "UUID:[I;%d,%d,%d,%d],CustomName:\"%s\",CustomNameVisible:1b,Invulnerable:1b,"
                        + "equipment:{mainhand:{id:\"soulblade:verdant_mender\",count:1}}",
                (int) (a >> 32), (int) a, (int) (b >> 32), (int) b, who);
        String at = String.format(Locale.ROOT, "%.2f %.2f %.2f", p.getX(), p.getY(), p.getZ());
        // a person-shaped mannequin with her own skin; if that fails, the little flying spirit
        int ok = Cmd.run((ServerLevel) p.level(), p.position(), "summon minecraft:mannequin " + at
                + " {profile:{texture:\"soulblade:entity/companion/yuki\",model:\"slim\"},hide_description:1b," + common + "}");
        if (ok <= 0) {
            ok = Cmd.run((ServerLevel) p.level(), p.position(), "summon minecraft:allay " + at
                    + " {PersistenceRequired:1b,CanPickUpLoot:0b,drop_chances:{mainhand:0f}," + common + "}");
        }
        if (ok > 0) p.setAttached(TYPE, id.toString());
    }

    /** Walks the mannequin after you (it has no brain of its own). */
    private static void walk(Entity e, ServerPlayer p) {
        double d = e.distanceTo(p);
        e.lookAt(EntityAnchorArgument.Anchor.EYES, p.getEyePosition());
        if (d > 16.0) { e.teleportTo(p.getX(), p.getY(), p.getZ()); return; }
        if (d <= 3.0) return;
        Vec3 to = new Vec3(p.getX() - e.getX(), 0, p.getZ() - e.getZ());
        if (to.lengthSqr() < 1.0E-4) return;
        Vec3 step = to.normalize().scale(d > 6.0 ? 0.3 : 0.2);
        double up = e.horizontalCollision ? 0.5 : 0.0;      // hop up ledges
        e.move(MoverType.SELF, new Vec3(step.x, up, step.z));
    }

    public static void dismiss(ServerPlayer p) {
        Entity old = find(p);
        if (old != null) old.discard();
        p.setAttached(TYPE, "");
        STAYING.remove(p.getUUID());
    }

    private static Entity find(ServerPlayer p) {
        String id = p.getAttachedOrCreate(TYPE);
        if (id.isEmpty()) return null;
        try {
            Entity e = ((ServerLevel) p.level()).getEntity(UUID.fromString(id));
            return e != null && e.isAlive() ? e : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static boolean isMine(ServerPlayer p, Entity e) {
        return e.getUUID().toString().equals(p.getAttachedOrCreate(TYPE));
    }

    public static void clear() {
        STAYING.clear();
        NEXT_HEAL.clear();
        REPLIES.clear();
    }

    // ------------------------------------------------------------------ following and healing

    public static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String reply = REPLIES.remove(p.getUUID());
            if (reply != null) say(p, reply);
            if (p.getAttachedOrCreate(TYPE).isEmpty() || !p.isAlive()) continue;

            Entity mob = find(p);
            if (mob == null) {                       // left behind (or you changed dimension): come back
                if (t % 100 == 0 && !STAYING.contains(p.getUUID())) summon(p);
                continue;
            }
            CompanionAI.tick(p, t);
            if (t % 20 == 0) fight(p, mob);
            boolean stay = STAYING.contains(p.getUUID());
            if (!stay) CompanionBrain.act(p, mob, t);
            else if (mob instanceof Mob m && t % 5 == 0) m.getNavigation().stop();

            if (p.getHealth() < p.getMaxHealth() && t >= NEXT_HEAL.getOrDefault(p.getUUID(), 0)
                    && mob.distanceToSqr(p) < 10.0 * 10.0) {
                heal(p, mob);
                NEXT_HEAL.put(p.getUUID(), t + (p.getHealth() < 8.0f ? HEAL_EVERY / 2 : HEAL_EVERY));   // faster when you're badly hurt
            }
        }

        // tidy up companions that no online player owns
        if (t % 200 == 0) {
            Set<String> owned = new HashSet<>();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) owned.add(p.getAttachedOrCreate(TYPE));
            for (ServerLevel level : server.getAllLevels()) {
                List<Entity> strays = new ArrayList<>();
                for (Entity e : level.getAllEntities()) {
                    if ((e.getType() == EntityType.ALLAY || BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals("mannequin"))
                            && e.hasCustomName()
                            && e.getName().getString().endsWith(TAG_NAME) && !owned.contains(e.getUUID().toString())) {
                        strays.add(e);
                    }
                }
                for (Entity e : strays) e.discard();
            }
        }
    }

    private static void heal(ServerPlayer p, Entity mob) {
        p.heal(HEAL_HEARTS * 2.0f);
        for (MobEffectInstance effect : new ArrayList<>(p.getActiveEffects())) {
            if (effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) p.removeEffect(effect.getEffect());
        }
        ServerLevel level = (ServerLevel) p.level();
        level.sendParticles(ParticleTypes.HEART, p.getX(), p.getY() + 1.4, p.getZ(), 4, 0.4, 0.4, 0.4, 0.0);
        level.playSound(null, mob.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8f, 1.6f);
    }

    // ------------------------------------------------------------------ talking

    public static void setStay(ServerPlayer p, boolean stay) {
        if (stay) STAYING.add(p.getUUID()); else STAYING.remove(p.getUUID());
    }

    public static void order(ServerPlayer p, String words) {
        Entity me = find(p);
        if (me != null) {
            STAYING.remove(p.getUUID());
            CompanionBrain.command(p, me, words);
        }
    }

    public static void healNow(ServerPlayer p) {
        Entity mob = find(p);
        if (mob != null) heal(p, mob);
    }

    /** She defends you: strikes the closest monster near her once a second. */
    private static void fight(ServerPlayer p, Entity me) {
        ServerLevel level = (ServerLevel) p.level();
        LivingEntity closest = null;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, me.getBoundingBox().inflate(4.0),
                e -> e.isAlive() && e.getType().getCategory() == MobCategory.MONSTER
                        && e.getType() != EntityType.ENDERMAN && e.getType() != EntityType.ZOMBIFIED_PIGLIN)) {
            if (closest == null || e.distanceToSqr(me) < closest.distanceToSqr(me)) closest = e;
        }
        if (closest == null) return;
        me.lookAt(EntityAnchorArgument.Anchor.EYES, closest.getEyePosition());
        if (me instanceof LivingEntity living) living.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        closest.hurtServer(level, level.damageSources().playerAttack(p), 5.0f);
    }

    public static void say(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal("<" + name() + "> ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
    }

    public static void greet(ServerPlayer p) {
        REPLIES.put(p.getUUID(), answer(p, "hello"));
    }

    public static void toggleStay(ServerPlayer p) {
        if (!STAYING.remove(p.getUUID())) {
            STAYING.add(p.getUUID());
            REPLIES.put(p.getUUID(), "I'll wait here.");
        } else {
            REPLIES.put(p.getUUID(), "Coming with you!");
        }
    }

    /** Called for every chat message; the companion only answers when you use its name. */
    public static void onChat(ServerPlayer p, String message) {
        if (p.getAttachedOrCreate(TYPE).isEmpty()) return;
        String clean = clean(message);
        Entity near = find(p);
        boolean aloneAndClose = p.level().getServer().getPlayerList().getPlayers().size() == 1
                && near != null && near.distanceToSqr(p) < 6.0 * 6.0;
        if (!clean.contains(clean(name())) && !(CompanionAI.enabled() && aloneAndClose)) return;

        Entity me = find(p);
        if (me != null) {
            String done = CompanionBrain.command(p, me, clean);
            if (done != null) {
                STAYING.remove(p.getUUID());
                REPLIES.put(p.getUUID(), done);
                return;
            }
        }
        if (clean.contains(" stay ") || clean.contains(" wait ")) STAYING.add(p.getUUID());
        if (clean.contains(" follow ") || clean.contains(" come ")) STAYING.remove(p.getUUID());
        Entity mob = find(p);
        if (mob != null && (clean.contains(" heal ") || clean.contains(" cure "))) heal(p, mob);

        if (CompanionAI.enabled()) CompanionAI.ask(p, message);
        else REPLIES.put(p.getUUID(), answer(p, message));
    }

    private static String clean(String s) {
        return " " + s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim() + " ";
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("soulblade-companion.txt");
    }

    private static List<String> lines() {
        try {
            if (!Files.exists(file())) Files.writeString(file(), DEFAULTS, StandardCharsets.UTF_8);
            return Files.readAllLines(file(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return List.of(DEFAULTS.split("\n"));
        }
    }

    public static String name() {
        for (String line : lines()) {
            if (line.startsWith("name:") && !line.substring(5).isBlank()) return line.substring(5).trim();
        }
        return "Yuki";
    }

    private static String answer(ServerPlayer p, String message) {
        String said = clean(message);
        String fallback = "Hmm?";
        for (String line : lines()) {
            int eq = line.indexOf('=');
            if (line.startsWith("#") || eq < 0) continue;
            String[] choices = line.substring(eq + 1).split("\\|");
            for (String key : line.substring(0, eq).split(",")) {
                boolean any = key.trim().equals("*");
                if (!any && (key.isBlank() || !said.contains(clean(key)))) continue;
                String pick = choices[ThreadLocalRandom.current().nextInt(choices.length)].trim()
                        .replace("{player}", p.getName().getString())
                        .replace("{hearts}", String.valueOf((int) Math.ceil(p.getHealth() / 2.0f)))
                        .replace("{energy}", String.valueOf(PlayerEnergy.get(p).energy()));
                if (any) fallback = pick;
                else return pick;
            }
        }
        return fallback;
    }

    private static final String DEFAULTS = String.join("\n",
            "# Your companion's answers. Save the file and the next message uses it.",
            "# Format:   word, another phrase = answer | another answer (one is picked at random)",
            "# You can use {player}, {hearts} and {energy}. The line with * is used when nothing matches.",
            "name: Yuki",
            "how are you = Better now that you're here, {player}. | Ready for anything!",
            "heal, cure = Hold still... there you go. | I've got you.",
            "stay, wait = I'll wait right here.",
            "follow, come = Right behind you!",
            "energy = You have {energy} energy.",
            "health, hearts = You're at {hearts} hearts.",
            "boss, swordmaster = Watch for the chime, then dodge sideways!",
            "thank, thanks = Any time, {player}.",
            "who are you = I'm your spirit companion. I keep you in one piece.",
            "hello, hi, hey = Hi {player}! | Hey there!",
            "bye, goodnight = See you soon, {player}.",
            "* = I'm not sure what to say to that. | Tell me more, {player}.") + "\n";
}
