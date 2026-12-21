package com.soulblade;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Energy belongs to the PLAYER, not the sword. It is saved with the player, survives death,
 * has no upper limit, and is gained whether or not you are holding the sword.
 */
public record PlayerEnergy(int energy, int kills, boolean unlimited, int angle) {

    public static final String[] ANGLE_NAMES = {"Vertical", "Diagonal /", "Sideways", "Diagonal \\"};

    public static final Codec<PlayerEnergy> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("energy").forGetter(PlayerEnergy::energy),
            Codec.INT.fieldOf("kills").forGetter(PlayerEnergy::kills),
            Codec.BOOL.optionalFieldOf("unlimited", false).forGetter(PlayerEnergy::unlimited),
            Codec.INT.optionalFieldOf("angle", 0).forGetter(PlayerEnergy::angle)
    ).apply(i, PlayerEnergy::new));

    public static final AttachmentType<PlayerEnergy> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "player_energy"),
            builder -> builder
                    .persistent(CODEC)
                    .copyOnDeath()
                    .initializer(() -> new PlayerEnergy(0, 0, false, 0)));

    public static PlayerEnergy get(Player p) { return p.getAttachedOrCreate(TYPE); }

    private static void set(ServerPlayer p, PlayerEnergy e) {
        p.setAttached(TYPE, e);
        send(p, e);
    }

    /** Tells the player's client how much energy they have (drives the HUD bar). */
    public static void sync(ServerPlayer p) { send(p, get(p)); }

    private static void send(ServerPlayer p, PlayerEnergy e) {
        if (!ServerPlayNetworking.canSend(p, EnergySyncPayload.TYPE)) return;
        ServerPlayNetworking.send(p, new EnergySyncPayload(e.energy, e.kills, e.unlimited, e.angle));
    }

    /** Called on any kill by the player (sword or not). */
    public static void addKill(ServerPlayer player, int gain) {
        PlayerEnergy old = get(player);
        set(player, new PlayerEnergy(old.unlimited ? old.energy : old.energy + gain, old.kills + 1, old.unlimited, old.angle));
    }

    /** Takes energy away (never below zero). Does nothing in unlimited mode. */
    public static void spend(ServerPlayer player, int amount) {
        PlayerEnergy e = get(player);
        if (e.unlimited) return;
        set(player, new PlayerEnergy(Math.max(0, e.energy - amount), e.kills, false, e.angle));
    }

    /** Slow passive gain, only up to the passive cap. */
    public static void regen(ServerPlayer player) {
        PlayerEnergy e = get(player);
        if (e.unlimited || e.energy >= EnergyRules.PASSIVE_CAP) return;
        set(player, new PlayerEnergy(Math.min(EnergyRules.PASSIVE_CAP, e.energy + EnergyRules.REGEN_AMOUNT), e.kills, false, e.angle));
    }

    public static void setUnlimited(ServerPlayer player, boolean on) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(e.energy, e.kills, on, e.angle));
    }

    public static void add(ServerPlayer player, int amount) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(Math.max(0, e.energy + amount), e.kills, e.unlimited, e.angle));
    }

    public static void fill(ServerPlayer player) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(Math.max(e.energy, 100), e.kills, e.unlimited, e.angle));
    }

    /** Switches the slash angle: vertical -> diagonal / -> sideways -> diagonal \\ -> vertical. */
    public static void cycleAngle(ServerPlayer player) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(e.energy, e.kills, e.unlimited, (e.angle + 1) % 4));
    }
}
