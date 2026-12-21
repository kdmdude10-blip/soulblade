package com.soulblade;

import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/** The sword stores nothing. It just spends the PLAYER's energy to fire a slash. */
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
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS; // swing animation; the server decides the rest
        }

        ServerPlayer sp = (ServerPlayer) player;
        if (!PlayerEnergy.trySpend(sp, EnergyRules.SLASH_COST)) {
            PlayerEnergy e = PlayerEnergy.get(sp);
            sp.displayClientMessage(Component.literal("Not enough energy (" + e.energy() + "/"
                    + EnergyRules.SLASH_COST + ")").withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }

        SlashWaves.spawn((ServerLevel) level, sp, PlayerEnergy.get(sp).level());
        sp.getCooldowns().addCooldown(sp.getItemInHand(hand), EnergyRules.SLASH_COOLDOWN_TICKS);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext ctx, TooltipDisplay display,
                                Consumer<Component> tip, TooltipFlag flag) {
        tip.accept(Component.literal("Right click: light cleave (" + EnergyRules.SLASH_COST + " energy)")
                .withStyle(ChatFormatting.WHITE));
        tip.accept(Component.literal("Uses your own soul energy, earned from kills")
                .withStyle(ChatFormatting.GRAY));
    }
}
