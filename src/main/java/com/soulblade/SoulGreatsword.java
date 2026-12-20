package com.soulblade;

import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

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

        slash((ServerLevel) level, sp, PlayerEnergy.get(sp).level());
        sp.getCooldowns().addCooldown(sp.getItemInHand(hand), EnergyRules.SLASH_COOLDOWN_TICKS);
        PlayerEnergy.showBar(sp);
        return InteractionResult.SUCCESS;
    }

    private void slash(ServerLevel level, Player player, int energyLevel) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 right = new Vec3(-look.z, 0, look.x).normalize();
        double range = EnergyRules.SLASH_BASE_RANGE + EnergyRules.SLASH_RANGE_PER_LEVEL * energyLevel;
        float damage = EnergyRules.SLASH_BASE_DAMAGE + EnergyRules.SLASH_DAMAGE_PER_LEVEL * energyLevel;

        AABB box = player.getBoundingBox().inflate(range);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e.isAlive() && !player.isAlliedTo(e))) {
            Vec3 to = target.getBoundingBox().getCenter().subtract(eye);
            if (to.length() > range) continue;
            if (to.normalize().dot(look) < 0.6) continue;
            target.hurtServer(level, level.damageSources().playerAttack(player), damage);
            target.knockback(0.8, -look.x, -look.z);
        }

        for (double f = 2.0; f <= range; f += 2.0) {
            for (double lat = -f * 0.45; lat <= f * 0.45; lat += 0.6) {
                Vec3 p = eye.add(look.scale(f)).add(right.scale(lat)).add(0, -0.4, 0);
                level.sendParticles(ParticleTypes.SWEEP_ATTACK, p.x, p.y, p.z, 1, 0, 0, 0, 0);
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p.x, p.y, p.z, 1, 0.1, 0.1, 0.1, 0.01);
            }
        }
        level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP,
                SoundSource.PLAYERS, 1.2f, 0.6f);
        level.playSound(null, player.blockPosition(), SoundEvents.WITHER_SHOOT,
                SoundSource.PLAYERS, 0.4f, 1.5f);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext ctx, TooltipDisplay display,
                                Consumer<Component> tip, TooltipFlag flag) {
        tip.accept(Component.literal("Right click: Slash (" + EnergyRules.SLASH_COST + " energy)")
                .withStyle(ChatFormatting.DARK_AQUA));
        tip.accept(Component.literal("Uses your own soul energy, earned from kills")
                .withStyle(ChatFormatting.GRAY));
    }
}
