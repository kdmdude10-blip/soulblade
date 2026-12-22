package com.soulblade;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server: "the fast-charge key is down / up". */
public record FastChargePayload(boolean fast) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<FastChargePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "fast_charge"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FastChargePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, FastChargePayload::fast,
            FastChargePayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
