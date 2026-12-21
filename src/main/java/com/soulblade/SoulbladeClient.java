package com.soulblade;

import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;

/** Client side: draws the energy / charge panel in the top right and handles the G key (slash angle). */
public class SoulbladeClient implements ClientModInitializer {

    private static volatile boolean known = false;
    private static volatile int energy = 0, kills = 0, angle = 0;
    private static volatile boolean unlimited = false;
    private static volatile int chargeTicks = 0;

    private static KeyMapping cycleKey;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(EnergySyncPayload.TYPE, (payload, context) -> {
            energy = payload.energy();
            kills = payload.kills();
            unlimited = payload.unlimited();
            angle = payload.angle();
            known = true;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> known = false);

        // G = change the slash angle
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "main"));
        cycleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.soulblade.cycle_angle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (cycleKey.consumeClick()) {
                if (client.player != null) ClientPlayNetworking.send(new CycleAnglePayload());
            }
            // how long you've been holding right click with the sword
            if (client.player != null && client.player.isUsingItem()
                    && client.player.getUseItem().getItem() instanceof SoulGreatsword) {
                chargeTicks = Math.min(EnergyRules.STEP_TICKS * EnergyRules.MAX_STEPS, chargeTicks + 1);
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

        final int barW = 130, barH = 9;
        int x = mc.getWindow().getGuiScaledWidth() - barW - 10;
        int y = 8;
        boolean charging = chargeTicks > 0;
        int bottom = y + 11 + barH + 5 + (charging ? 9 : 0) + 11;

        // panel
        g.fill(x - 5, y - 4, x + barW + 5, bottom, 0xB0080A10);
        g.fill(x - 5, y - 4, x + barW + 5, y - 3, 0xFFE6B422);

        // top row: what the shot will do (while charging) on the left, energy percent on the right
        boolean canFire = unlimited || energy >= EnergyRules.MIN_ENERGY_TO_FIRE;
        int steps = EnergyRules.effectiveSteps(chargeTicks, energy, unlimited);
        String left;
        int leftColor = 0xFFE6B422;
        if (!canFire) {
            left = "Need " + EnergyRules.MIN_ENERGY_TO_FIRE + "%";
            leftColor = 0xFFFF7070;
        } else if (charging) {
            left = String.format(Locale.ROOT, "%.0f hearts | %.0f blocks",
                    EnergyRules.hearts(steps), EnergyRules.range(steps));
        } else {
            left = "Hold right click";
        }
        String right = unlimited ? "UNLIMITED" : (energy + "%");
        int rightColor = unlimited ? 0xFFFFD34D : (energy > 100 ? 0xFFFFE9A0 : 0xFFE8F8FF);
        g.drawString(mc.font, left, x, y, leftColor, true);
        g.drawString(mc.font, right, x + barW - mc.font.width(right), y, rightColor, true);

        // energy bar: full at 100%, glows brighter past 100%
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
        if (!unlimited) {
            int mark = barW * EnergyRules.MIN_ENERGY_TO_FIRE / 100;
            g.fill(x + mark, by, x + mark + 1, by + barH, 0xFFFFFFFF);
        }

        // charge bar (only while holding right click): full at 5 s, keeps going while your energy allows
        int rowBottom = by + barH + 4;
        if (charging) {
            int held = EnergyRules.stepsFor(chargeTicks);
            boolean capped = held > EnergyRules.maxStepsAffordable(energy, unlimited);
            int w = Math.min(barW, barW * Math.min(chargeTicks, EnergyRules.FULL_CHARGE_TICKS) / EnergyRules.FULL_CHARGE_TICKS);
            g.fill(x - 1, rowBottom - 1, x + barW + 1, rowBottom + 5, 0xFF000000);
            g.fill(x, rowBottom, x + barW, rowBottom + 4, 0xFF2A2210);
            int color = capped ? 0xFFE0703A : (chargeTicks > EnergyRules.FULL_CHARGE_TICKS ? 0xFFFFF2B0 : 0xFFE6A800);
            g.fill(x, rowBottom, x + w, rowBottom + 4, color);
            rowBottom += 9;
        }

        // slash angle (press G)
        String angleName = PlayerEnergy.ANGLE_NAMES[Math.floorMod(angle, PlayerEnergy.ANGLE_NAMES.length)];
        g.drawString(mc.font, "Angle: " + angleName + "  [G]", x, rowBottom + 1, 0xFFB5BCCB, true);
    }
}
