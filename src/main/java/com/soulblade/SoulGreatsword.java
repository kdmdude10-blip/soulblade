package com.soulblade;

import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/**
 * The sword stores nothing. Hold right click to charge, release to fire a gold slash powered by YOUR energy.
 * The actual firing happens in SwordCharge when you let go.
 */
public class SoulGreatsword extends Item {

    /** Pass in Item.Properties that already have setId(...) called. */
    public SoulGreatsword(Item.Properties props) {
        super(props
                .sword(ToolMaterial.NETHERITE, 5.0f, -3.0f) // big hit, slow swing
                .rarity(Rarity.EPIC)
                .fireResistant());
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide()) {
            PlayerEnergy e = PlayerEnergy.get(player);
            if (!e.unlimited() && e.energy() < EnergyRules.MIN_ENERGY_TO_FIRE) {
                ((ServerPlayer) player).displayClientMessage(Component.literal("Need at least "
                        + EnergyRules.MIN_ENERGY_TO_FIRE + " energy (you have " + e.energy() + ")")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.FAIL;
            }
        }
        player.startUsingItem(hand); // start charging, like drawing a bow
        return InteractionResult.CONSUME;
    }

    // Keep "using" the item for as long as right click is held (both the 1.21.2+ and older signatures,
    // so whichever one the game calls is covered).
    public int getUseDuration(ItemStack stack, LivingEntity entity) { return 72000; }
    public int getUseDuration(ItemStack stack) { return 72000; }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext ctx, TooltipDisplay display,
                                Consumer<Component> tip, TooltipFlag flag) {
        tip.accept(Component.literal("Hold right click to charge, release to fire")
                .withStyle(ChatFormatting.GOLD));
        tip.accept(Component.literal("Every 0.5s held: +2 hearts, +5 blocks (1s = 4 hearts, 5s = 20)")
                .withStyle(ChatFormatting.GRAY));
        tip.accept(Component.literal("Hold mouse button 4 while charging to charge faster")
                .withStyle(ChatFormatting.GRAY));
        tip.accept(Component.literal("Hold G and draw the shape of the slash. Hit for 8+ hearts to break blocks (costs energy).")
                .withStyle(ChatFormatting.GRAY));
    }
}
