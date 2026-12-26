package com.soulblade;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Client -> server: "I pressed the flash step key." */
public record FlashStepPayload() implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<FlashStepPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "flash_step"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FlashStepPayload> CODEC =
            StreamCodec.unit(new FlashStepPayload());

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
