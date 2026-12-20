package com.soulblade;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

public class SoulbladeMod implements ModInitializer {
    public static final String MOD_ID = "soulblade";

    public static Item SOUL_GREATSWORD;

    @Override
    public void onInitialize() {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM,
                Identifier.fromNamespaceAndPath(MOD_ID, "soul_greatsword"));
        SOUL_GREATSWORD = Registry.register(BuiltInRegistries.ITEM, key,
                new SoulGreatsword(new Item.Properties().setId(key)));

        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.COMBAT)
                .register(entries -> entries.accept(SOUL_GREATSWORD));

        // Any kill by a player gives that player energy, no sword needed.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(source.getEntity() instanceof ServerPlayer player)) return;
            int gain = EnergyRules.energyFor(entity);
            if (gain > 0) PlayerEnergy.addKill(player, gain);
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            int t = server.getTickCount();
            boolean regen = t % EnergyRules.REGEN_INTERVAL_TICKS == 0;
            boolean hud = t % 10 == 0;
            if (!regen && !hud) return;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (regen) PlayerEnergy.regen(p);
                if (hud && p.getMainHandItem().getItem() instanceof SoulGreatsword) {
                    PlayerEnergy.showBar(p);
                }
            }
        });
    }
}
