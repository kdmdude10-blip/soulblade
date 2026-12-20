package com.soulblade;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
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
public record PlayerEnergy(int energy, int kills) {

    public static final Codec<PlayerEnergy> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("energy").forGetter(PlayerEnergy::energy),
            Codec.INT.fieldOf("kills").forGetter(PlayerEnergy::kills)
    ).apply(i, PlayerEnergy::new));

    public static final AttachmentType<PlayerEnergy> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "player_energy"),
            builder -> builder
                    .persistent(CODEC)
                    .copyOnDeath()
                    .initializer(() -> new PlayerEnergy(0, 0)));

    public int level()    { return EnergyRules.levelForKills(kills); }
    public int capacity() { return EnergyRules.capacity(level()); }

    public static PlayerEnergy get(Player p) { return p.getAttachedOrCreate(TYPE); }
    private static void set(Player p, PlayerEnergy e) { p.setAttached(TYPE, e); }

    /** Called on any kill by the player (sword or not). */
    public static void addKill(ServerPlayer player, int gain) {
        PlayerEnergy old = get(player);
        int kills = old.kills + 1;
        int cap = EnergyRules.capacity(EnergyRules.levelForKills(kills));
        PlayerEnergy now = new PlayerEnergy(Math.min(cap, old.energy + gain), kills);
        set(player, now);

        if (now.level() > old.level()) {
            player.sendSystemMessage(Component.literal("Your soul energy reached level " + now.level()
                    + "! Max energy is now " + cap + ".").withStyle(ChatFormatting.GOLD));
            player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP,
                    SoundSource.PLAYERS, 1.0f, 1.0f);
        }
        player.displayClientMessage(Component.literal("+" + gain + " energy  (" + now.energy + "/" + cap + ")")
                .withStyle(ChatFormatting.AQUA), true);
    }

    /** Returns true and removes the energy if the player has enough. */
    public static boolean trySpend(ServerPlayer player, int cost) {
        PlayerEnergy e = get(player);
        if (e.energy < cost) return false;
        set(player, new PlayerEnergy(e.energy - cost, e.kills));
        return true;
    }

    public static void regen(ServerPlayer player) {
        PlayerEnergy e = get(player);
        int cap = e.capacity();
        if (e.energy < cap) {
            set(player, new PlayerEnergy(Math.min(cap, e.energy + EnergyRules.REGEN_AMOUNT), e.kills));
        }
    }

    public static void showBar(ServerPlayer player) {
        PlayerEnergy e = get(player);
        player.displayClientMessage(Component.literal("Energy " + e.energy + " / " + e.capacity()
                + "   Lv " + e.level() + "   Kills " + e.kills).withStyle(ChatFormatting.AQUA), true);
    }
}
