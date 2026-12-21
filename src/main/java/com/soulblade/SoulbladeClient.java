package com.soulblade;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;

/** Client side: receives your energy and draws the energy bar (and the charge bar) in the top right. */
public class SoulbladeClient implements ClientModInitializer {

    private static volatile boolean known = false;
    private static volatile int energy = 0, kills = 0;
    private static volatile boolean unlimited = false;
    private static volatile int chargeTicks = 0;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(EnergySyncPayload.TYPE, (payload, context) -> {
            energy = payload.energy();
            kills = payload.kills();
            unlimited = payload.unlimited();
            known = true;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> known = false);

        // how long you've been holding right click with the sword
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player != null && client.player.isUsingItem()
                    && client.player.getUseItem().getItem() instanceof SoulGreatsword) {
                chargeTicks = Math.min(EnergyRules.FULL_CHARGE_TICKS, chargeTicks + 1);
            } else {
                chargeTicks = 0;
            }
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "energy_bar"),
                SoulbladeClient::renderHud);
    }

    private static void renderHud(GuiGraphics g, DeltaTracker tickCounter) {
        Minecraft mc = Minecraft.getInstance();
        if (!known || mc.player == null || mc.options.hideGui) return;

        final int barW = 120, barH = 9;
        int x = mc.getWindow().getGuiScaledWidth() - barW - 10;
        int y = 8;
        boolean charging = chargeTicks > 0;
        int bottom = y + 11 + barH + 5 + (charging ? 9 : 0);

        // panel
        g.fill(x - 5, y - 4, x + barW + 5, bottom, 0xB0080A10);
        g.fill(x - 5, y - 4, x + barW + 5, y - 3, 0xFFE6B422);

        // text row: expected damage on the left, energy percent on the right
        double effective = unlimited ? Math.max(energy, 100) : energy;
        boolean canFire = unlimited || energy >= EnergyRules.MIN_ENERGY_TO_FIRE;
        String left;
        if (canFire) {
            float hearts = EnergyRules.hearts(effective);
            left = String.format(java.util.Locale.ROOT, "Slash %.0f hearts", hearts);
        } else {
            left = "Need " + EnergyRules.MIN_ENERGY_TO_FIRE + "%";
        }
        String right = unlimited ? "UNLIMITED" : (energy + "%");
        int rightColor = unlimited ? 0xFFFFD34D : (energy > 100 ? 0xFFFFE9A0 : 0xFFE8F8FF);
        g.drawString(mc.font, left, x, y, canFire ? 0xFFE6B422 : 0xFFFF7070, true);
        g.drawString(mc.font, right, x + barW - mc.font.width(right), y, rightColor, true);

        // energy bar: full at 100%, the bar glows brighter once you go past 100%
        int by = y + 11;
        g.fill(x - 1, by - 1, x + barW + 1, by + barH + 1, 0xFF000000);
        g.fill(x, by, x + barW, by + barH, 0xFF161A24);
        int filled = unlimited ? barW : Math.min(barW, barW * Math.min(energy, 100) / 100);
        boolean over = unlimited || energy > 100;
        int main = over ? 0xFFFFB920 : 0xFF2FB8F5;
        int shine = over ? 0xFFFFE9A0 : 0xFF8FE6FF;
        if (filled > 0) {
            g.fill(x, by, x + filled, by + barH, main);
            g.fill(x, by, x + filled, by + 3, shine);
        }
        // tick mark at the minimum energy needed to fire
        if (!unlimited) {
            int mark = barW * EnergyRules.MIN_ENERGY_TO_FIRE / 100;
            g.fill(x + mark, by, x + mark + 1, by + barH, 0xFFFFFFFF);
        }

        // charge bar (only while holding right click with the sword)
        if (charging) {
            int cy = by + barH + 4;
            int w = barW * chargeTicks / EnergyRules.FULL_CHARGE_TICKS;
            boolean full = chargeTicks >= EnergyRules.FULL_CHARGE_TICKS;
            g.fill(x - 1, cy - 1, x + barW + 1, cy + 5, 0xFF000000);
            g.fill(x, cy, x + barW, cy + 4, 0xFF2A2210);
            g.fill(x, cy, x + w, cy + 4, full ? 0xFFFFF2B0 : 0xFFE6A800);
        }
    }
}
