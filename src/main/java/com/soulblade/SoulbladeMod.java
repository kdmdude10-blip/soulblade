package com.soulblade;

import java.util.function.Function;

import com.mojang.brigadier.arguments.IntegerArgumentType;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

public class SoulbladeMod implements ModInitializer {
    public static final String MOD_ID = "soulblade";

    public static Item SOUL_GREATSWORD;
    public static Item HEAL_SWORD;
    public static Item BLACK_KIMONO;
    public static Item BLACK_HAKAMA;
    public static Item MOONLIT_STEEL;
    public static Item MOONLIT_HANDLE;
    public static Item ENERGY_STEEL;
    public static Item ENERGY_HANDLE;
    public static Block SOUL_ANVIL;
    public static Item SOUL_ANVIL_ITEM;

    private static <T extends Item> T register(String name, Function<Item.Properties, T> factory) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MOD_ID, name));
        return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
    }

    @Override
    public void onInitialize() {
        // register all saved player data up front, so it loads correctly after a restart
        java.util.List.of(PlayerEnergy.TYPE, HealList.TYPE, Companion.TYPE, FlashStep.LEARNED);

        // Items
        SOUL_GREATSWORD = register("soul_greatsword", SoulGreatsword::new);
        HEAL_SWORD = register("verdant_mender", HealSword::new);
        BLACK_KIMONO = register("black_kimono", p -> new ClothingItem(p,
                net.minecraft.world.entity.EquipmentSlot.CHEST, "Worn: natural energy recovery x2"));
        BLACK_HAKAMA = register("black_hakama", p -> new ClothingItem(p,
                net.minecraft.world.entity.EquipmentSlot.LEGS, "Matching trousers for the black kimono"));
        MOONLIT_STEEL = register("moonlit_steel", p -> new Item(p.rarity(Rarity.RARE)));
        MOONLIT_HANDLE = register("moonlit_handle", p -> new Item(p.rarity(Rarity.RARE)));
        ENERGY_STEEL = register("energy_steel", p -> new Item(p.rarity(Rarity.RARE)));
        ENERGY_HANDLE = register("energy_handle", p -> new Item(p.rarity(Rarity.RARE)));

        // The Soul Forge: a big anvil block where the sword is made
        Identifier anvilId = Identifier.fromNamespaceAndPath(MOD_ID, "soul_anvil");
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, anvilId);
        SOUL_ANVIL = Registry.register(BuiltInRegistries.BLOCK, blockKey,
                new Block(BlockBehaviour.Properties.of()
                        .setId(blockKey)
                        .strength(5.0f, 1200.0f)
                        .requiresCorrectToolForDrops()
                        .sound(SoundType.ANVIL)
                        .noOcclusion()));
        ResourceKey<Item> anvilItemKey = ResourceKey.create(Registries.ITEM, anvilId);
        SOUL_ANVIL_ITEM = Registry.register(BuiltInRegistries.ITEM, anvilItemKey,
                new BlockItem(SOUL_ANVIL, new Item.Properties().setId(anvilItemKey).useBlockDescriptionPrefix()));

        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.COMBAT)
                .register(entries -> { entries.accept(SOUL_GREATSWORD); entries.accept(HEAL_SWORD); entries.accept(BLACK_KIMONO); entries.accept(BLACK_HAKAMA); });
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS).register(entries -> {
            entries.accept(ENERGY_STEEL);
            entries.accept(ENERGY_HANDLE);
            entries.accept(MOONLIT_STEEL);
            entries.accept(MOONLIT_HANDLE);
        });
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS)
                .register(entries -> entries.accept(SOUL_ANVIL_ITEM));

        // Networking: sends your energy to your screen for the HUD bar
        PayloadTypeRegistry.playS2C().register(EnergySyncPayload.TYPE, EnergySyncPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(HealSyncPayload.TYPE, HealSyncPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(SetShapePayload.TYPE, SetShapePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(FastChargePayload.TYPE, FastChargePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(FlashStepPayload.TYPE, FlashStepPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(FlashStepPayload.TYPE,
                (payload, context) -> FlashStep.use(context.player()));
        ServerPlayNetworking.registerGlobalReceiver(FastChargePayload.TYPE,
                (payload, context) -> SwordCharge.setFast(context.player().getUUID(), payload.fast()));
        ServerPlayNetworking.registerGlobalReceiver(SetShapePayload.TYPE,
                (payload, context) -> PlayerEnergy.setShape(context.player(), payload.points()));

        // The Soul Forge crafting (floating parts)
        UseBlockCallback.EVENT.register(Altar::onUse);

        // Companion: talk in chat; right click to greet, sneak + right click to stay / follow
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) ->
                Companion.onChat(sender, message.signedContent()));
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClientSide() || hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (!(player instanceof ServerPlayer owner) || !Companion.isMine(owner, entity)) return InteractionResult.PASS;
            if (owner.isShiftKeyDown()) Companion.toggleStay(owner);
            else Companion.greet(owner);
            return InteractionResult.SUCCESS;
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("companion")
                        .then(Commands.literal("summon").executes(ctx -> {
                            Companion.summon(ctx.getSource().getPlayerOrException());
                            return 1;
                        }))
                        .then(Commands.literal("dismiss").executes(ctx -> {
                            Companion.dismiss(ctx.getSource().getPlayerOrException());
                            ctx.getSource().sendSuccess(() -> Component.literal("Your companion has gone."), false);
                            return 1;
                        }))));

        // Seraph's Grace: right click a player with the sword to select / unselect them for healing
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClientSide() || hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (!(player.getMainHandItem().getItem() instanceof HealSword)) return InteractionResult.PASS;
            if (!(player instanceof ServerPlayer owner) || !(entity instanceof ServerPlayer target)) return InteractionResult.PASS;
            if (target == owner) return InteractionResult.PASS;
            HealSword.toggleSelect(owner, target);
            return InteractionResult.SUCCESS;
        });

        // Any kill by a player gives that player energy, no sword needed.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            BossFight.onDeath(entity, source.getEntity());
            if (!(source.getEntity() instanceof ServerPlayer player)) return;
            int gain = EnergyRules.energyFor(entity);
            if (gain > 0) PlayerEnergy.addKill(player, gain);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            SlashWaves.clear();
            HealSword.clearCooldowns();
            BossFight.clear();
            Companion.clear();
            CompanionBrain.clear();
            BlockRegen.restoreAll();
            FlashStep.clear();
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            SlashWaves.tick(server);
            SwordCharge.tick(server);
            Recovery.tick(server);
            BossFight.tick(server);
            Companion.tick(server);
            BlockRegen.tick(server);
            FlashStep.tick(server);
            if (server.getTickCount() % 10 == 0) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (p.getMainHandItem().getItem() instanceof HealSword || p.getOffhandItem().getItem() instanceof HealSword) {
                        HealSword.sync(p);
                    }
                }
            }
            if (server.getTickCount() % 20 == 0) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) PlayerEnergy.sync(p);
            }
        });

        // /healsword list  -> who the Seraph's Grace will heal      /healsword clear -> unselect everyone
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("healsword")
                        .then(Commands.literal("clear").executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            HealList.clear(p);
                            ctx.getSource().sendSuccess(() -> Component.literal("Nobody is selected now."), false);
                            return 1;
                        }))
                        .then(Commands.literal("list").executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            StringBuilder names = new StringBuilder();
                            for (String id : HealList.get(p)) {
                                try {
                                    ServerPlayer t = ctx.getSource().getServer().getPlayerList().getPlayer(java.util.UUID.fromString(id));
                                    if (t != null) names.append(names.length() > 0 ? ", " : "").append(t.getName().getString());
                                } catch (IllegalArgumentException ignored) { }
                            }
                            final String text = names.length() == 0 ? "Nobody online is selected." : "Selected: " + names;
                            ctx.getSource().sendSuccess(() -> Component.literal(text), false);
                            return 1;
                        }))));

        // /soulboss summon | remove   (creative mode only)
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("soulboss")
                        .then(Commands.literal("summon").executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            if (!p.isCreative()) {
                                ctx.getSource().sendFailure(Component.literal("Creative mode only. In survival, use a Wither Skeleton Skull on the Soul Forge."));
                                return 0;
                            }
                            boolean ok = BossFight.summon((net.minecraft.server.level.ServerLevel) p.level(),
                                    p.position().add(p.getLookAngle().x * 6, 0.5, p.getLookAngle().z * 6));
                            ctx.getSource().sendSuccess(() -> Component.literal(ok ? "The Swordmaster arrives." : "Could not summon (is one already alive?)"), false);
                            return ok ? 1 : 0;
                        }))
                        .then(Commands.literal("remove").executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            if (!p.isCreative()) {
                                ctx.getSource().sendFailure(Component.literal("Creative mode only."));
                                return 0;
                            }
                            BossFight.removeAll((net.minecraft.server.level.ServerLevel) p.level());
                            ctx.getSource().sendSuccess(() -> Component.literal("Boss removed."), false);
                            return 1;
                        }))));

        // /soulenergy unlimited  -> toggles infinite energy for you (full-power slashes that cost nothing)
        // /soulenergy fill       -> brings you up to 100%
        // /soulenergy add <n>    -> adds n percent
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("soulenergy")
                        .then(Commands.literal("unlimited").executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            final boolean on = !PlayerEnergy.get(p).unlimited();
                            PlayerEnergy.setUnlimited(p, on);
                            ctx.getSource().sendSuccess(
                                    () -> Component.literal("Unlimited energy: " + (on ? "ON" : "OFF")), false);
                            return 1;
                        }))
                        .then(Commands.literal("fill").executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            PlayerEnergy.fill(p);
                            ctx.getSource().sendSuccess(() -> Component.literal("Energy filled to 100."), false);
                            return 1;
                        }))
                        .then(Commands.literal("add").then(
                                Commands.argument("amount", IntegerArgumentType.integer(-100000, 100000))
                                        .executes(ctx -> {
                                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                                            final int n = IntegerArgumentType.getInteger(ctx, "amount");
                                            PlayerEnergy.add(p, n);
                                            ctx.getSource().sendSuccess(
                                                    () -> Component.literal("Energy changed by " + n + "."), false);
                                            return 1;
                                        })))));
    }
}
