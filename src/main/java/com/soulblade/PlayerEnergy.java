package com.soulblade;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;

/**
 * Energy belongs to the PLAYER, not the sword. It is saved with the player, survives death,
 * has no upper limit, and is gained whether or not you are holding the sword.
 * Also remembers the slash shape you drew (pairs of x,y numbers from -100 to 100, y up).
 */
public record PlayerEnergy(int energy, int kills, boolean unlimited, List<Integer> shape) {

    public static final Codec<PlayerEnergy> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("energy").forGetter(PlayerEnergy::energy),
            Codec.INT.fieldOf("kills").forGetter(PlayerEnergy::kills),
            Codec.BOOL.optionalFieldOf("unlimited", false).forGetter(PlayerEnergy::unlimited),
            Codec.INT.listOf().optionalFieldOf("shape", List.<Integer>of()).forGetter(PlayerEnergy::shape)
    ).apply(i, PlayerEnergy::new));

    public static final AttachmentType<PlayerEnergy> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "player_energy"),
            builder -> builder
                    .persistent(CODEC)
                    .copyOnDeath()
                    .initializer(() -> new PlayerEnergy(0, 0, false, List.<Integer>of())));

    public static PlayerEnergy get(Player p) { return p.getAttachedOrCreate(TYPE); }

    private static void set(ServerPlayer p, PlayerEnergy e) {
        p.setAttached(TYPE, e);
        send(p, e);
    }

    /** Tells the player's client how much energy they have and what shape they drew. */
    public static void sync(ServerPlayer p) { send(p, get(p)); }

    private static void send(ServerPlayer p, PlayerEnergy e) {
        if (!ServerPlayNetworking.canSend(p, EnergySyncPayload.TYPE)) return;
        ServerPlayNetworking.send(p, new EnergySyncPayload(e.energy, e.kills, e.unlimited, e.shape));
    }

    /** Called on any kill by the player (sword or not). */
    public static void addKill(ServerPlayer player, int gain) {
        PlayerEnergy old = get(player);
        set(player, new PlayerEnergy(old.unlimited ? old.energy : old.energy + gain, old.kills + 1, old.unlimited, old.shape));
    }

    /** Takes energy away (never below zero). Does nothing in unlimited mode. */
    public static void spend(ServerPlayer player, int amount) {
        if (amount <= 0) return;
        PlayerEnergy e = get(player);
        if (e.unlimited) return;
        set(player, new PlayerEnergy(Math.max(0, e.energy - amount), e.kills, false, e.shape));
    }

    /** Slow passive gain, with no upper limit. */
    public static void regen(ServerPlayer player) {
        PlayerEnergy e = get(player);
        if (e.unlimited) return;
        int amount = EnergyRules.REGEN_AMOUNT;
        if (player.getItemBySlot(EquipmentSlot.CHEST).is(SoulbladeMod.BLACK_KIMONO)) amount *= EnergyRules.KIMONO_MULTIPLIER;
        set(player, new PlayerEnergy(e.energy + amount, e.kills, false, e.shape));
    }

    public static void setUnlimited(ServerPlayer player, boolean on) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(e.energy, e.kills, on, e.shape));
    }

    public static void add(ServerPlayer player, int amount) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(Math.max(0, e.energy + amount), e.kills, e.unlimited, e.shape));
    }

    public static void fill(ServerPlayer player) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(Math.max(e.energy, 100), e.kills, e.unlimited, e.shape));
    }

    /** Saves the slash shape you drew. */
    public static void setShape(ServerPlayer player, List<Integer> points) {
        if (points == null || points.size() < 6 || points.size() > 128 || points.size() % 2 != 0) return;
        List<Integer> clean = new ArrayList<>();
        for (int v : points) clean.add(Math.max(-100, Math.min(100, v)));
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(e.energy, e.kills, e.unlimited, List.copyOf(clean)));
    }
}
