package com.soulblade;

import java.util.function.Function;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

public class SoulbladeMod implements ModInitializer {
    public static final String MOD_ID = "soulblade";

    public static Item SOUL_GREATSWORD;
    public static Item ENERGY_STEEL;
    public static Item ENERGY_HANDLE;

    private static <T extends Item> T register(String name, Function<Item.Properties, T> factory) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MOD_ID, name));
        return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
    }

    @Override
    public void onInitialize() {
        // Items
        SOUL_GREATSWORD = register("soul_greatsword", SoulGreatsword::new);
        ENERGY_STEEL = register("energy_steel", p -> new Item(p.rarity(Rarity.RARE)));
        ENERGY_HANDLE = register("energy_handle", p -> new Item(p.rarity(Rarity.RARE)));

        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.COMBAT)
                .register(entries -> entries.accept(SOUL_GREATSWORD));
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS).register(entries -> {
            entries.accept(ENERGY_STEEL);
            entries.accept(ENERGY_HANDLE);
        });

        // Networking: sends your energy to your screen for the HUD bar
        PayloadTypeRegistry.playS2C().register(EnergySyncPayload.TYPE, EnergySyncPayload.CODEC);

        // The floating-parts crafting altar
        UseBlockCallback.EVENT.register(Altar::onUse);

        // Any kill by a player gives that player energy, no sword needed.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(source.getEntity() instanceof ServerPlayer player)) return;
            int gain = EnergyRules.energyFor(entity);
            if (gain > 0) PlayerEnergy.addKill(player, gain);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> SlashWaves.clear());

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            SlashWaves.tick(server);
            int t = server.getTickCount();
            boolean regen = t % EnergyRules.REGEN_INTERVAL_TICKS == 0;
            boolean sync = t % 20 == 0;
            if (!regen && !sync) return;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (regen) PlayerEnergy.regen(p);
                if (sync) PlayerEnergy.sync(p);
            }
        });

        // /soulenergy unlimited   -> toggles infinite energy for you
        // /soulenergy fill        -> fills your energy bar once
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
                            ctx.getSource().sendSuccess(() -> Component.literal("Energy filled."), false);
                            return 1;
                        }))));
    }
}
