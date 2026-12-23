package com.soulblade;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** The players you have selected for the Verdant Mender to heal. Saved with you, kept after death. */
public final class HealList {
    private HealList() {}

    public static final int MAX_SELECTED = 16;

    public static final AttachmentType<List<String>> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "heal_list"),
            builder -> builder
                    .persistent(Codec.STRING.listOf())
                    .copyOnDeath()
                    .initializer(() -> List.<String>of()));

    public static List<String> get(Player p) { return p.getAttachedOrCreate(TYPE); }

    /** Adds the player if they aren't selected, removes them if they are. Returns true if they are selected now. */
    public static boolean toggle(ServerPlayer owner, UUID id) {
        List<String> list = new ArrayList<>(get(owner));
        String s = id.toString();
        boolean now;
        if (list.remove(s)) {
            now = false;
        } else {
            if (list.size() >= MAX_SELECTED) return false;
            list.add(s);
            now = true;
        }
        owner.setAttached(TYPE, List.copyOf(list));
        return now;
    }

    public static void clear(ServerPlayer owner) {
        owner.setAttached(TYPE, List.<String>of());
    }
}
