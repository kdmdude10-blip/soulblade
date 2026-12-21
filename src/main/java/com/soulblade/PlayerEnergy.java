package com.soulblade;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

/**
 * Energy belongs to the PLAYER, not the sword. It is saved with the player,
 * survives death, and is gained whether or not you are holding the sword.
 */
public record PlayerEnergy(int energy, int kills, boolean unlimited) {

    public static final Codec<PlayerEnergy> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("energy").forGetter(PlayerEnergy::energy),
            Codec.INT.fieldOf("kills").forGetter(PlayerEnergy::kills),
            Codec.BOOL.optionalFieldOf("unlimited", false).forGetter(PlayerEnergy::unlimited)
    ).apply(i, PlayerEnergy::new));

    public static final AttachmentType<PlayerEnergy> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "player_energy"),
            builder -> builder
                    .persistent(CODEC)
                    .copyOnDeath()
                    .initializer(() -> new PlayerEnergy(0, 0, false)));

    public int level()    { return EnergyRules.levelForKills(kills); }
    public int capacity() { return EnergyRules.capacity(level()); }

    public static PlayerEnergy get(Player p) { return p.getAttachedOrCreate(TYPE); }

    private static void set(ServerPlayer p, PlayerEnergy e) {
        p.setAttached(TYPE, e);
        send(p, e);
    }

    /** Tells the player's client how much energy they have (drives the HUD bar). */
    public static void sync(ServerPlayer p) { send(p, get(p)); }

    private static void send(ServerPlayer p, PlayerEnergy e) {
        if (!ServerPlayNetworking.canSend(p, EnergySyncPayload.TYPE)) return;
        ServerPlayNetworking.send(p, new EnergySyncPayload(e.energy, e.capacity(), e.level(), e.kills, e.unlimited));
    }

    /** Called on any kill by the player (sword or not). */
    public static void addKill(ServerPlayer player, int gain) {
        PlayerEnergy old = get(player);
        int kills = old.kills + 1;
        int cap = EnergyRules.capacity(EnergyRules.levelForKills(kills));
        int energy = old.unlimited ? cap : Math.min(cap, old.energy + gain);
        PlayerEnergy now = new PlayerEnergy(energy, kills, old.unlimited);
        set(player, now);

        if (now.level() > old.level()) {
            player.sendSystemMessage(Component.literal("Your soul energy reached level " + now.level()
                    + "! Max energy is now " + cap + ".").withStyle(ChatFormatting.GOLD));
            player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP,
                    SoundSource.PLAYERS, 1.0f, 1.0f);
        }
    }

    /** Returns true and removes the energy if the player has enough (always true when unlimited). */
    public static boolean trySpend(ServerPlayer player, int cost) {
        PlayerEnergy e = get(player);
        if (e.unlimited) return true;
        if (e.energy < cost) return false;
        set(player, new PlayerEnergy(e.energy - cost, e.kills, false));
        return true;
    }

    public static void regen(ServerPlayer player) {
        PlayerEnergy e = get(player);
        if (e.unlimited) return;
        int cap = e.capacity();
        if (e.energy < cap) {
            set(player, new PlayerEnergy(Math.min(cap, e.energy + EnergyRules.REGEN_AMOUNT), e.kills, false));
        }
    }

    public static void setUnlimited(ServerPlayer player, boolean on) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(on ? e.capacity() : e.energy, e.kills, on));
    }

    public static void fill(ServerPlayer player) {
        PlayerEnergy e = get(player);
        set(player, new PlayerEnergy(e.capacity(), e.kills, e.unlimited));
    }
}
