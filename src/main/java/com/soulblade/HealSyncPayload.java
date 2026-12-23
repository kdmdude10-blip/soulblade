package com.soulblade;

import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> client: who is selected (rows are "inRange;hearts;name"), cooldown ticks left, and how many are selected. */
public record HealSyncPayload(List<String> rows, int cooldown, int total) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<HealSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "heal_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, HealSyncPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(32)), HealSyncPayload::rows,
            ByteBufCodecs.VAR_INT, HealSyncPayload::cooldown,
            ByteBufCodecs.VAR_INT, HealSyncPayload::total,
            HealSyncPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
