package com.soulblade;

import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;

/** The black kimono (chest) and hakama (legs). Wearing the kimono doubles natural energy recovery. */
public class ClothingItem extends Item {

    private final String note;

    public ClothingItem(Item.Properties props, EquipmentSlot slot, String note) {
        super(props.stacksTo(1).component(DataComponents.EQUIPPABLE, Equippable.builder(slot)
                .setAsset(ResourceKey.create(EquipmentAssets.ROOT_ID,
                        Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "black_kimono")))
                .build()));
        this.note = note;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext ctx, TooltipDisplay display,
                                Consumer<Component> tip, TooltipFlag flag) {
        tip.accept(Component.literal(note).withStyle(ChatFormatting.GRAY));
    }
}
