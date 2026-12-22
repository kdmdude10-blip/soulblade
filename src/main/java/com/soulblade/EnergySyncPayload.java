package com.soulblade;

import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> client: your current energy and your drawn slash shape, so the HUD can show them. */
public record EnergySyncPayload(int energy, int kills, boolean unlimited, List<Integer> shape)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<EnergySyncPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "energy_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EnergySyncPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, EnergySyncPayload::energy,
            ByteBufCodecs.VAR_INT, EnergySyncPayload::kills,
            ByteBufCodecs.BOOL, EnergySyncPayload::unlimited,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(130)), EnergySyncPayload::shape,
            EnergySyncPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
