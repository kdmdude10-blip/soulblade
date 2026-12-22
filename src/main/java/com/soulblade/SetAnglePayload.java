package com.soulblade;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server: "I drew a slash at this angle" (0-179 degrees; 0 = straight up and down, 90 = sideways). */
public record SetAnglePayload(int angle) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<SetAnglePayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "set_angle"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SetAnglePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetAnglePayload::angle,
            SetAnglePayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
