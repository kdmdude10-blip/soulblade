package com.soulblade;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Seraph's Grace: a sword that heals the players you have selected.
 *  - Right click a player: select / unselect them.
 *  - Right click the air: heal every selected player within range (costs a little energy each).
 *  - Sneak + right click the air: select / unselect yourself.
 */
public class HealSword extends Item {

    public static final double RANGE = 24.0;          // blocks
    public static final float HEAL_HEARTS = 6.0f;     // hearts restored per use, per player
    public static final int ENERGY_PER_PLAYER = 20;   // energy each healed player costs (free in unlimited mode)
    public static final int HUNGER_RESTORED = 10;    // food points (10 = 5 drumsticks)
    public static final int COOLDOWN_TICKS = 300;       // 15 seconds

    /** Server tick at which each player's cooldown ends (only used to draw the panel). */
    private static final Map<UUID, Integer> READY_AT = new HashMap<>();

    public static void clearCooldowns() { READY_AT.clear(); }

    /** Sends the panel information to the player's screen. */
    public static void sync(ServerPlayer sp) {
        if (!ServerPlayNetworking.canSend(sp, HealSyncPayload.TYPE)) return;
        List<String> ids = HealList.get(sp);
        List<String> rows = new ArrayList<>();
        for (String id : ids) {
            ServerPlayer t;
            try {
                t = sp.level().getServer().getPlayerList().getPlayer(UUID.fromString(id));
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (t == null) continue;                          // offline
            boolean near = t.isAlive() && t.level() == sp.level() && t.distanceToSqr(sp) <= RANGE * RANGE;
            String name = t == sp ? "You" : t.getName().getString();
            rows.add((near ? "1" : "0") + ";" + String.format(Locale.ROOT, "%.1f", t.getHealth() / 2.0f) + ";" + name);
        }
        int left = Math.max(0, READY_AT.getOrDefault(sp.getUUID(), 0) - sp.level().getServer().getTickCount());
        ServerPlayNetworking.send(sp, new HealSyncPayload(rows, left, ids.size()));
    }

    public HealSword(Item.Properties props) {
        super(props.sword(ToolMaterial.DIAMOND, 3.0f, -2.4f).rarity(Rarity.RARE));
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        ServerPlayer sp = (ServerPlayer) player;
        ItemStack stack = sp.getItemInHand(hand);

        if (sp.isShiftKeyDown()) {
            toggleSelect(sp, sp);
            return InteractionResult.SUCCESS;
        }
        healSelected(sp, stack);
        return InteractionResult.SUCCESS;
    }

    /** Selects or unselects a player. Used when you right click them (or yourself, when sneaking). */
    public static void toggleSelect(ServerPlayer owner, ServerPlayer target) {
        boolean selected = HealList.toggle(owner, target.getUUID());
        sync(owner);
        int total = HealList.get(owner).size();
        String who = target == owner ? "yourself" : target.getName().getString();
        if (selected) {
            owner.displayClientMessage(Component.literal("Selected " + who + "  (" + total + " selected)")
                    .withStyle(ChatFormatting.GREEN), true);
            ((ServerLevel) target.level()).sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    target.getX(), target.getY() + 1.2, target.getZ(), 10, 0.4, 0.6, 0.4, 0.0);
        } else if (total >= HealList.MAX_SELECTED && !HealList.get(owner).contains(target.getUUID().toString())) {
            owner.displayClientMessage(Component.literal("You can select at most " + HealList.MAX_SELECTED
                    + " players").withStyle(ChatFormatting.RED), true);
        } else {
            owner.displayClientMessage(Component.literal("Unselected " + who + "  (" + total + " selected)")
                    .withStyle(ChatFormatting.GRAY), true);
        }
    }

    private static void healSelected(ServerPlayer sp, ItemStack stack) {
        List<String> ids = HealList.get(sp);
        if (ids.isEmpty()) {
            sp.displayClientMessage(Component.literal("Nobody selected. Right click a player with the sword to select them.")
                    .withStyle(ChatFormatting.YELLOW), true);
            return;
        }

        // everyone selected who is nearby and alive, closest first
        List<ServerPlayer> targets = new ArrayList<>();
        for (String s : ids) {
            ServerPlayer t;
            try {
                t = sp.level().getServer().getPlayerList().getPlayer(UUID.fromString(s));
            } catch (IllegalArgumentException e) {
                continue;
            }
            if (t == null || !t.isAlive() || t.level() != sp.level()) continue;
            if (t.distanceToSqr(sp) > RANGE * RANGE) continue;
            targets.add(t);
        }
        targets.sort(Comparator.comparingDouble(t -> t.distanceToSqr(sp)));
        if (targets.isEmpty()) {
            sp.displayClientMessage(Component.literal("None of your selected players are within " + (int) RANGE + " blocks.")
                    .withStyle(ChatFormatting.YELLOW), true);
            return;
        }

        PlayerEnergy pe = PlayerEnergy.get(sp);
        int energy = pe.energy();
        ServerLevel level = (ServerLevel) sp.level();
        int healed = 0;
        for (ServerPlayer t : targets) {
            if (!pe.unlimited()) {
                if (energy < ENERGY_PER_PLAYER) break;
                energy -= ENERGY_PER_PLAYER;
            }
            t.heal(HEAL_HEARTS * 2.0f);                       // 1 heart = 2 health
            // wash away every harmful potion effect (poison, wither, slowness, weakness, blindness, ...)
            for (MobEffectInstance effect : new ArrayList<>(t.getActiveEffects())) {
                if (effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                    t.removeEffect(effect.getEffect());
                }
            }
            // fill their hunger back up as well
            FoodData food = t.getFoodData();
            int foodLevel = Math.min(20, food.getFoodLevel() + HUNGER_RESTORED);
            food.setFoodLevel(foodLevel);
            food.setSaturation(Math.min(foodLevel, food.getSaturationLevel() + 6.0f));
            healed++;

            level.sendParticles(ParticleTypes.HEART, t.getX(), t.getY() + 1.4, t.getZ(), 6, 0.4, 0.5, 0.4, 0.0);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, t.getX(), t.getY() + 1.0, t.getZ(), 14, 0.5, 0.7, 0.5, 0.0);
            level.playSound(null, t.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 1.3f);
            if (t != sp) beam(level, sp, t);
            if (t != sp) {
                t.displayClientMessage(Component.literal("Healed by " + sp.getName().getString())
                        .withStyle(ChatFormatting.GREEN), true);
            }
        }

        if (healed == 0) {
            sp.displayClientMessage(Component.literal("Not enough energy (each player costs " + ENERGY_PER_PLAYER + ")")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        if (!pe.unlimited()) PlayerEnergy.spend(sp, healed * ENERGY_PER_PLAYER);
        sp.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);
        READY_AT.put(sp.getUUID(), sp.level().getServer().getTickCount() + COOLDOWN_TICKS);
        sync(sp);
        sp.displayClientMessage(Component.literal("Healed " + healed + (healed == 1 ? " player" : " players"))
                .withStyle(ChatFormatting.GREEN), true);
    }

    /** A thin trail of green sparkles from you to the player you healed. */
    private static void beam(ServerLevel level, ServerPlayer from, ServerPlayer to) {
        Vec3 a = from.getEyePosition().add(0, -0.4, 0);
        Vec3 b = to.getEyePosition().add(0, -0.4, 0);
        Vec3 d = b.subtract(a);
        double len = d.length();
        int n = (int) Math.min(40, Math.ceil(len / 0.8));
        for (int i = 1; i < n; i++) {
            Vec3 p = a.add(d.scale(i / (double) n));
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0.0);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext ctx, TooltipDisplay display,
                                Consumer<Component> tip, TooltipFlag flag) {
        tip.accept(Component.literal("Right click a player: select / unselect them").withStyle(ChatFormatting.GREEN));
        tip.accept(Component.literal("Right click the air: heal your selected players within "
                + (int) RANGE + " blocks").withStyle(ChatFormatting.GREEN));
        tip.accept(Component.literal("Sneak + right click the air: select yourself").withStyle(ChatFormatting.GRAY));
        tip.accept(Component.literal("Also restores hunger and removes harmful potion effects").withStyle(ChatFormatting.AQUA));
        tip.accept(Component.literal("Heals " + (int) HEAL_HEARTS + " hearts, costs " + ENERGY_PER_PLAYER
                + " energy per player").withStyle(ChatFormatting.GRAY));
    }
}
