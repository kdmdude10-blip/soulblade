package com.soulblade;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;

/** Client side: receives your energy and draws the energy bar in the top right. */
public class SoulbladeClient implements ClientModInitializer {

    private static volatile boolean known = false;
    private static volatile int energy = 0, capacity = 100, level = 1, kills = 0;
    private static volatile boolean unlimited = false;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(EnergySyncPayload.TYPE, (payload, context) -> {
            energy = payload.energy();
            capacity = Math.max(1, payload.capacity());
            level = payload.level();
            kills = payload.kills();
            unlimited = payload.unlimited();
            known = true;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> known = false);

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "energy_bar"),
                SoulbladeClient::renderHud);
    }

    private static void renderHud(GuiGraphics g, DeltaTracker tickCounter) {
        Minecraft mc = Minecraft.getInstance();
        if (!known || mc.player == null || mc.options.hideGui) return;

        final int barW = 112, barH = 9;
        int x = mc.getWindow().getGuiScaledWidth() - barW - 10;
        int y = 8;

        // panel
        g.fill(x - 5, y - 4, x + barW + 5, y + 11 + barH + 5, 0xB0080A10);
        g.fill(x - 5, y - 4, x + barW + 5, y - 3, 0xFF3CCBFF);

        // text row: level on the left, numbers on the right
        String left = "Lv " + level;
        String right = unlimited ? "UNLIMITED" : (energy + " / " + capacity);
        int textColor = unlimited ? 0xFFFFD34D : 0xFFE8F8FF;
        g.drawString(mc.font, left, x, y, 0xFF9FB7C9, true);
        g.drawString(mc.font, right, x + barW - mc.font.width(right), y, textColor, true);

        // bar
        int by = y + 11;
        g.fill(x - 1, by - 1, x + barW + 1, by + barH + 1, 0xFF000000);
        g.fill(x, by, x + barW, by + barH, 0xFF161A24);

        int filled = unlimited ? barW : Math.min(barW, barW * energy / capacity);
        int main = unlimited ? 0xFFFFB920 : 0xFF2FB8F5;
        int shine = unlimited ? 0xFFFFE08A : 0xFF8FE6FF;
        if (filled > 0) {
            g.fill(x, by, x + filled, by + barH, main);
            g.fill(x, by, x + filled, by + 3, shine);
        }

        // little tick showing how much a slash costs
        if (!unlimited) {
            int cost = Math.min(barW - 1, barW * EnergyRules.SLASH_COST / capacity);
            g.fill(x + cost, by, x + cost + 1, by + barH, 0xFFFFFFFF);
        }
    }
}
