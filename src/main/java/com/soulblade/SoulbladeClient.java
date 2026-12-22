package com.soulblade;

import java.util.ArrayList;
import java.util.List;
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

/**
 * Client side:
 *  - the energy / charge panel in the top right
 *  - "draw the slash": hold G with the sword, move the mouse to draw the cut, let go to lock it in
 */
public class SoulbladeClient implements ClientModInitializer {

    private static volatile boolean known = false;
    private static volatile int energy = 0, kills = 0, angle = 0;
    private static volatile boolean unlimited = false;
    private static volatile int chargeTicks = 0;

    private static KeyMapping drawKey;
    private static boolean drawing = false;
    private static final List<double[]> STROKE = new ArrayList<>();   // points in GUI coordinates

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(EnergySyncPayload.TYPE, (payload, context) -> {
            energy = payload.energy();
            kills = payload.kills();
            unlimited = payload.unlimited();
            angle = payload.angle();
            known = true;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { known = false; drawing = false; });

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "main"));
        drawKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.soulblade.draw_slash", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (drawKey.consumeClick()) { /* we use isDown() below */ }

            boolean holding = client.player != null
                    && (client.player.getMainHandItem().getItem() instanceof SoulGreatsword
                    || client.player.getOffhandItem().getItem() instanceof SoulGreatsword);
            boolean down = drawKey.isDown();
            if (!drawing && down && holding && client.screen == null) {
                beginDraw(client);
            } else if (drawing && (!down || !holding || client.screen != null)) {
                endDraw(client);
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

    // ------------------------------------------------------------------ drawing the slash

    private static void beginDraw(Minecraft mc) {
        drawing = true;
        STROKE.clear();
        mc.mouseHandler.releaseMouse();   // frees the cursor so moving the mouse draws instead of turning the camera
    }

    private static void endDraw(Minecraft mc) {
        drawing = false;
        if (mc.screen == null) mc.mouseHandler.grabMouse();
        int roll = fitRoll();
        STROKE.clear();
        if (roll >= 0 && mc.player != null) {
            angle = roll;
            ClientPlayNetworking.send(new SetAnglePayload(roll));
        }
    }

    private static void sampleCursor(Minecraft mc) {
        double sx = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / (double) mc.getWindow().getScreenWidth();
        double sy = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / (double) mc.getWindow().getScreenHeight();
        if (STROKE.isEmpty()) { STROKE.add(new double[]{sx, sy}); return; }
        double[] last = STROKE.get(STROKE.size() - 1);
        if (Math.hypot(sx - last[0], sy - last[1]) >= 2.0) STROKE.add(new double[]{sx, sy});
    }

    /** Best-fit line through the drawn stroke, as a slash roll (0 = vertical, 90 = sideways). -1 if the stroke was too short. */
    private static int fitRoll() {
        double ang = fitScreenAngle();
        if (Double.isNaN(ang)) return -1;
        double theta = Math.toDegrees(-ang);                 // screen angle with "up" positive
        return Math.floorMod((int) Math.round(90.0 - theta), 180);
    }

    /** Angle of the stroke's main axis in screen coordinates (radians), NaN if too short. */
    private static double fitScreenAngle() {
        int n = STROKE.size();
        if (n < 3) return Double.NaN;
        double mx = 0, my = 0;
        for (double[] p : STROKE) { mx += p[0]; my += p[1]; }
        mx /= n; my /= n;
        double cxx = 0, cyy = 0, cxy = 0, minX = 1e9, maxX = -1e9, minY = 1e9, maxY = -1e9;
        for (double[] p : STROKE) {
            double dx = p[0] - mx, dy = p[1] - my;
            cxx += dx * dx; cyy += dy * dy; cxy += dx * dy;
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
        }
        if (Math.hypot(maxX - minX, maxY - minY) < 25.0) return Double.NaN;
        return 0.5 * Math.atan2(2 * cxy, cxx - cyy);
    }

    private static void dot(GuiGraphics g, double x, double y, int half, int color) {
        g.fill((int) x - half, (int) y - half, (int) x + half + 1, (int) y + half + 1, color);
    }

    private static void line(GuiGraphics g, double cx, double cy, double screenAngle, double halfLen, int color) {
        for (double t = -halfLen; t <= halfLen; t += 2.0) {
            dot(g, cx + t * Math.cos(screenAngle), cy + t * Math.sin(screenAngle), 1, color);
        }
    }

    private static void renderDrawOverlay(GuiGraphics g, Minecraft mc) {
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        sampleCursor(mc);

        g.fill(0, 0, w, h, 0x38000000);
        String title = "Draw the slash with your mouse";
        String sub = "Let go of G to lock it in, then hold right click to charge";
        g.drawString(mc.font, title, (w - mc.font.width(title)) / 2, 24, 0xFFFFE9A0, true);
        g.drawString(mc.font, sub, (w - mc.font.width(sub)) / 2, 36, 0xFFB5BCCB, true);

        // the stroke so far, joined up
        double[] prev = null;
        for (double[] p : STROKE) {
            if (prev != null) {
                double dist = Math.hypot(p[0] - prev[0], p[1] - prev[1]);
                int steps = Math.max(1, (int) (dist / 2));
                for (int i = 1; i <= steps; i++) {
                    dot(g, prev[0] + (p[0] - prev[0]) * i / steps, prev[1] + (p[1] - prev[1]) * i / steps, 1, 0xFFFFD34D);
                }
            }
            prev = p;
        }
        // current cursor
        if (!STROKE.isEmpty()) {
            double[] last = STROKE.get(STROKE.size() - 1);
            dot(g, last[0], last[1], 2, 0xFFFFFFFF);
        }
        // the cut the game will use, through the middle of what you drew
        double ang = fitScreenAngle();
        if (!Double.isNaN(ang)) {
            double mx = 0, my = 0;
            for (double[] p : STROKE) { mx += p[0]; my += p[1]; }
            mx /= STROKE.size(); my /= STROKE.size();
            line(g, mx, my, ang, 70, 0xCCFFFFFF);
            String a = "Angle: " + fitRoll() + " degrees";
            g.drawString(mc.font, a, (w - mc.font.width(a)) / 2, h - 40, 0xFFFFFFFF, true);
        }
    }

    // ------------------------------------------------------------------ HUD panel

    private static void renderHud(GuiGraphics g, DeltaTracker tickCounter) {
        Minecraft mc = Minecraft.getInstance();
        if (!known || mc.player == null || mc.options.hideGui) return;
        if (drawing) renderDrawOverlay(g, mc);

        final int barW = 130, barH = 9;
        int x = mc.getWindow().getGuiScaledWidth() - barW - 10;
        int y = 8;
        boolean charging = chargeTicks > 0;
        int bottom = y + 11 + barH + 5 + (charging ? 9 : 0) + 13;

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

        // the slash you drew: a little line at its angle, plus the number
        String angleText = "Slash " + angle + "\u00B0  [hold G]";
        g.drawString(mc.font, angleText, x, rowBottom + 1, 0xFFB5BCCB, true);
        double screenAngle = -Math.toRadians(90.0 - angle);   // roll -> screen angle (y down)
        line(g, x + barW - 8, rowBottom + 5, screenAngle, 6, 0xFFFFD34D);
    }
}
