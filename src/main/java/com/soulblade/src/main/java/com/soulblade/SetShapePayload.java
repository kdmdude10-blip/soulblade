package com.soulblade;

import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server: "this is the shape I drew". Pairs of numbers x,y between -100 and 100 (y up). */
public record SetShapePayload(List<Integer> points) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SetShapePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "set_shape"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SetShapePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(130)), SetShapePayload::points,
            SetShapePayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
