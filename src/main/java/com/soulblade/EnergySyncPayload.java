package com.soulblade;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> client: your current energy, so the HUD bar can draw it. */
public record EnergySyncPayload(int energy, int capacity, int level, int kills, boolean unlimited)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<EnergySyncPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "energy_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EnergySyncPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, EnergySyncPayload::energy,
            ByteBufCodecs.VAR_INT, EnergySyncPayload::capacity,
            ByteBufCodecs.VAR_INT, EnergySyncPayload::level,
            ByteBufCodecs.VAR_INT, EnergySyncPayload::kills,
            ByteBufCodecs.BOOL, EnergySyncPayload::unlimited,
            EnergySyncPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
