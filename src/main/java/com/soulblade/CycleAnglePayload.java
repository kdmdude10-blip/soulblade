package com.soulblade;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server: "I pressed G, switch my slash angle." */
public record CycleAnglePayload() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<CycleAnglePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "cycle_angle"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CycleAnglePayload> CODEC =
            StreamCodec.unit(new CycleAnglePayload());

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
