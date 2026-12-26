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
 *  - the energy / charge panel in the top right (only while you hold the sword)
 *  - "draw the slash": hold G with the sword, draw ANY shape with the mouse, let go to lock it in.
 */
public class SoulbladeClient implements ClientModInitializer {

    private static volatile boolean known = false;
    private static volatile int energy = 0, kills = 0;
    private static volatile boolean unlimited = false;
    private static volatile int chargeTicks = 0;
    private static volatile List<Integer> shape = List.of();

    private static volatile List<String> healRows = List.of();
    private static volatile int healTotal = 0, healCooldown = 0;

    private static KeyMapping drawKey;
    private static KeyMapping fastKey;
    private static KeyMapping flashKey;
    private static boolean lastFast = false;
    private static boolean drawing = false;
    private static final List<double[]> STROKE = new ArrayList<>();   // points in GUI coordinates

    private static final int CYAN = 0xFF2FB8F5, CYAN_HI = 0xFF8FE6FF, WHITE = 0xFFE8F8FF;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(EnergySyncPayload.TYPE, (payload, context) -> {
            energy = payload.energy();
            kills = payload.kills();
            unlimited = payload.unlimited();
            shape = payload.shape();
            known = true;
        });
        ClientPlayNetworking.registerGlobalReceiver(HealSyncPayload.TYPE, (payload, context) -> {
            healRows = payload.rows();
            healTotal = payload.total();
            healCooldown = payload.cooldown();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { known = false; drawing = false; lastFast = false; });

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "main"));
        drawKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.soulblade.draw_slash", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, category));
        // hold mouse button 4 (the side button) to charge faster. You can rebind it in Controls.
        fastKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.soulblade.fast_charge", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_4, category));

        flashKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.soulblade.flash_step", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (flashKey.consumeClick()) {
                if (client.player != null) ClientPlayNetworking.send(new FlashStepPayload());
            }
            while (drawKey.consumeClick()) { /* we use isDown() below */ }
            if (healCooldown > 0) healCooldown--;
            while (fastKey.consumeClick()) { /* we use isDown() below */ }

            // tell the server when the fast-charge key goes down or up
            boolean fast = fastKey.isDown();
            if (fast != lastFast && client.player != null) {
                lastFast = fast;
                ClientPlayNetworking.send(new FastChargePayload(fast));
            }

            boolean down = drawKey.isDown();
            if (!drawing && down && holdingSword(client) && client.screen == null) {
                beginDraw(client);
            } else if (drawing && (!down || !holdingSword(client) || client.screen != null)) {
                endDraw(client);
            }

            if (client.player != null && client.player.isUsingItem()
                    && client.player.getUseItem().getItem() instanceof SoulGreatsword) {
                int inc = fastKey.isDown() ? EnergyRules.FAST_CHARGE_MULTIPLIER : 1;
                chargeTicks = Math.min(EnergyRules.STEP_TICKS * EnergyRules.MAX_STEPS, chargeTicks + inc);
            } else {
                chargeTicks = 0;
            }
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(SoulbladeMod.MOD_ID, "energy_bar"),
                SoulbladeClient::renderHud);
    }

    private static boolean holdingSword(Minecraft mc) {
        return mc.player != null
                && (mc.player.getMainHandItem().getItem() instanceof SoulGreatsword
                || mc.player.getOffhandItem().getItem() instanceof SoulGreatsword);
    }

    // ------------------------------------------------------------------ drawing the slash

    private static void beginDraw(Minecraft mc) {
        drawing = true;
        STROKE.clear();
        strokeGap = 4;
        shownFor = -1;
        mc.mouseHandler.releaseMouse();   // frees the cursor so moving the mouse draws instead of turning the camera
    }

    private static void endDraw(Minecraft mc) {
        drawing = false;
        if (mc.screen == null) mc.mouseHandler.grabMouse();
        List<Integer> pts = resample();
        STROKE.clear();
        if (pts != null && mc.player != null) {
            shape = pts;
            ClientPlayNetworking.send(new SetShapePayload(pts));
        }
    }

    private static int strokeGap = 4;                    // pixels between saved points (grows on very long drawings)
    private static List<double[]> shownCache = List.of();
    private static int shownFor = -1;

    private static void sampleCursor(Minecraft mc) {
        double sx = mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / (double) mc.getWindow().getScreenWidth();
        double sy = mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / (double) mc.getWindow().getScreenHeight();
        if (STROKE.isEmpty()) { STROKE.add(new double[]{sx, sy}); shownFor = -1; return; }
        double[] last = STROKE.get(STROKE.size() - 1);
        if (Math.hypot(sx - last[0], sy - last[1]) < strokeGap) return;
        STROKE.add(new double[]{sx, sy});
        shownFor = -1;
        // a very long scribble gets thinned out, so it never becomes slow to draw
        if (STROKE.size() > 160) {
            List<double[]> thinned = new ArrayList<>();
            for (int i = 0; i < STROKE.size(); i += 2) thinned.add(STROKE.get(i));
            thinned.add(STROKE.get(STROKE.size() - 1));
            STROKE.clear();
            STROKE.addAll(thinned);
            strokeGap *= 2;
        }
    }

    /** Three-point moving average, keeping both ends. */
    private static List<double[]> average(List<double[]> in, int passes) {
        List<double[]> pts = in;
        for (int pass = 0; pass < passes; pass++) {
            if (pts.size() < 3) return pts;
            List<double[]> sm = new ArrayList<>();
            sm.add(pts.get(0));
            for (int i = 1; i < pts.size() - 1; i++) {
                sm.add(new double[]{
                        (pts.get(i - 1)[0] + 2 * pts.get(i)[0] + pts.get(i + 1)[0]) / 4.0,
                        (pts.get(i - 1)[1] + 2 * pts.get(i)[1] + pts.get(i + 1)[1]) / 4.0});
            }
            sm.add(pts.get(pts.size() - 1));
            pts = sm;
        }
        return pts;
    }

    /** Corner cutting: turns a rough line into a smooth curve (keeps both ends). */
    private static List<double[]> chaikin(List<double[]> in, int rounds) {
        List<double[]> pts = in;
        for (int r = 0; r < rounds; r++) {
            if (pts.size() < 3) return pts;
            List<double[]> out = new ArrayList<>();
            out.add(pts.get(0));
            for (int i = 0; i < pts.size() - 1; i++) {
                double[] a = pts.get(i), b = pts.get(i + 1);
                out.add(new double[]{0.75 * a[0] + 0.25 * b[0], 0.75 * a[1] + 0.25 * b[1]});
                out.add(new double[]{0.25 * a[0] + 0.75 * b[0], 0.25 * a[1] + 0.75 * b[1]});
            }
            out.add(pts.get(pts.size() - 1));
            pts = out;
        }
        return pts;
    }

    /** The smoothed version of a stroke, used both for what you see while drawing and for what is sent. */
    private static List<double[]> smoothStroke(List<double[]> raw) {
        return chaikin(average(raw, 3), 2);
    }

    /** Turns what you drew into 64 evenly spaced points on a smooth curve, scaled to fit -100..100 with y up. Null if too small. */
    private static List<Integer> resample() {
        if (STROKE.size() < 3) return null;
        List<double[]> pts = smoothStroke(STROKE);

        int n = pts.size();
        double minX = 1e9, maxX = -1e9, minY = 1e9, maxY = -1e9;
        for (double[] p : pts) {
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
        }
        double half = Math.max(maxX - minX, maxY - minY) / 2.0;
        if (half < 3.0) return null;                        // basically just a click
        // The size you draw is the size you get: a drawing 60% of the screen tall (or bigger) is full size.
        double full = Minecraft.getInstance().getWindow().getGuiScaledHeight() * 0.3;
        double scale = Math.max(half, full);
        double cx = (minX + maxX) / 2.0, cy = (minY + maxY) / 2.0;

        double[] cum = new double[n];
        for (int i = 1; i < n; i++) {
            cum[i] = cum[i - 1] + Math.hypot(pts.get(i)[0] - pts.get(i - 1)[0], pts.get(i)[1] - pts.get(i - 1)[1]);
        }
        double total = cum[n - 1];
        if (total < 1.0) return null;

        final int count = 64;
        List<Integer> out = new ArrayList<>();
        int seg = 1;
        for (int k = 0; k < count; k++) {
            double target = total * k / (count - 1);
            while (seg < n - 1 && cum[seg] < target) seg++;
            double span = cum[seg] - cum[seg - 1];
            double t = span < 1.0E-9 ? 0 : (target - cum[seg - 1]) / span;
            double x = pts.get(seg - 1)[0] + (pts.get(seg)[0] - pts.get(seg - 1)[0]) * t;
            double y = pts.get(seg - 1)[1] + (pts.get(seg)[1] - pts.get(seg - 1)[1]) * t;
            out.add((int) Math.round(Math.max(-100, Math.min(100, (x - cx) / scale * 100.0))));
            out.add((int) Math.round(Math.max(-100, Math.min(100, -(y - cy) / scale * 100.0))));
        }
        return out;
    }

    /** A solid line of the given thickness through the points (no gaps). */
    private static void polyline(GuiGraphics g, List<double[]> pts, int thick, int color) {
        int lo = thick / 2;
        double[] prev = null;
        for (double[] p : pts) {
            if (prev != null) {
                double dist = Math.hypot(p[0] - prev[0], p[1] - prev[1]);
                int steps = Math.max(1, (int) Math.ceil(dist));
                for (int i = 1; i <= steps; i++) {
                    int px = (int) Math.round(prev[0] + (p[0] - prev[0]) * i / steps) - lo;
                    int py = (int) Math.round(prev[1] + (p[1] - prev[1]) * i / steps) - lo;
                    g.fill(px, py, px + thick, py + thick, color);
                }
            } else {
                g.fill((int) p[0] - lo, (int) p[1] - lo, (int) p[0] - lo + thick, (int) p[1] - lo + thick, color);
            }
            prev = p;
        }
    }

    /** Draws the saved shape into a small box (used in the panel). */
    private static void shapePreview(GuiGraphics g, List<Integer> pts, int boxX, int boxY, int boxW, int boxH, int color) {
        List<double[]> line = new ArrayList<>();
        if (pts == null || pts.size() < 6) {
            line.add(new double[]{boxX + boxW / 2.0, boxY});
            line.add(new double[]{boxX + boxW / 2.0, boxY + boxH});
        } else {
            for (int i = 0; i + 1 < pts.size(); i += 2) {
                line.add(new double[]{boxX + boxW / 2.0 + pts.get(i) / 100.0 * (boxW / 2.0),
                        boxY + boxH / 2.0 - pts.get(i + 1) / 100.0 * (boxH / 2.0)});
            }
        }
        polyline(g, line, 2, color);
    }

    /** Like polyline, but puts a square every couple of pixels instead of every pixel (much faster). */
    private static void fastLine(GuiGraphics g, List<double[]> pts, int thick, int color) {
        int lo = thick / 2;
        double[] prev = null;
        for (double[] p : pts) {
            if (prev == null) { prev = p; continue; }
            double dist = Math.hypot(p[0] - prev[0], p[1] - prev[1]);
            int steps = Math.max(1, (int) Math.ceil(dist / 2.0));
            for (int i = 1; i <= steps; i++) {
                int px = (int) (prev[0] + (p[0] - prev[0]) * i / steps) - lo;
                int py = (int) (prev[1] + (p[1] - prev[1]) * i / steps) - lo;
                g.fill(px, py, px + thick, py + thick, color);
            }
            prev = p;
        }
    }

    private static void renderDrawOverlay(GuiGraphics g, Minecraft mc) {
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        sampleCursor(mc);

        g.fill(0, 0, w, h, 0x38000000);
        String title = "Draw the shape of your slash";
        String sub = "Small drawing = small slash. Let go of G to lock it in.";
        g.drawString(mc.font, title, (w - mc.font.width(title)) / 2, 24, WHITE, true);
        g.drawString(mc.font, sub, (w - mc.font.width(sub)) / 2, 36, 0xFFB5BCCB, true);

        if (shownFor != STROKE.size()) {                    // only redo the smoothing when the drawing changes
            shownCache = chaikin(average(STROKE, 2), 1);
            shownFor = STROKE.size();
        }
        fastLine(g, shownCache, 6, 0xFF2A1C00);
        fastLine(g, shownCache, 3, 0xFFFFD34D);
        if (!STROKE.isEmpty()) {
            double[] last = STROKE.get(STROKE.size() - 1);
            g.fill((int) last[0] - 3, (int) last[1] - 3, (int) last[0] + 4, (int) last[1] + 4, 0xFFFFFFFF);
        }
    }

    // ------------------------------------------------------------------ HUD panel

    private static void renderHud(GuiGraphics g, DeltaTracker tickCounter) {
        Minecraft mc = Minecraft.getInstance();
        if (!known || mc.player == null || mc.options.hideGui) return;
        boolean mainHeal = mc.player.getMainHandItem().getItem() instanceof HealSword;
        boolean offHeal = mc.player.getOffhandItem().getItem() instanceof HealSword;
        if (mainHeal || (offHeal && !holdingSword(mc))) { renderHealPanel(g, mc); return; }
        if (!holdingSword(mc)) return;                      // the panel only shows while you hold the sword
        if (drawing) renderDrawOverlay(g, mc);

        final int barW = 130, barH = 9;
        int x = mc.getWindow().getGuiScaledWidth() - barW - 10;
        int y = 8;
        boolean charging = chargeTicks > 0;
        int bottom = y + 11 + barH + 5 + (charging ? 9 : 0) + 24;

        // panel
        g.fill(x - 5, y - 4, x + barW + 5, bottom, 0xB0080A10);
        g.fill(x - 5, y - 4, x + barW + 5, y - 3, CYAN);

        // top row: what the shot will do (while charging) on the left, how much energy you have on the right
        boolean canFire = unlimited || energy >= EnergyRules.MIN_ENERGY_TO_FIRE;
        int steps = EnergyRules.effectiveSteps(chargeTicks, energy, unlimited);
        String left;
        int leftColor = WHITE;
        if (!canFire) {
            left = "Need " + EnergyRules.MIN_ENERGY_TO_FIRE;
            leftColor = 0xFFFF7070;
        } else if (charging) {
            left = String.format(Locale.ROOT, "%.0f hearts | %.0f blocks",
                    EnergyRules.hearts(steps), EnergyRules.range(steps));
        } else {
            left = "Hold right click";
        }
        String right = unlimited ? "UNLIMITED" : String.valueOf(energy);
        g.drawString(mc.font, left, x, y, leftColor, true);
        g.drawString(mc.font, right, x + barW - mc.font.width(right), y, WHITE, true);

        // energy bar: full at 100 (the colour never changes)
        int by = y + 11;
        g.fill(x - 1, by - 1, x + barW + 1, by + barH + 1, 0xFF000000);
        g.fill(x, by, x + barW, by + barH, 0xFF161A24);
        int filled = unlimited ? barW : Math.min(barW, barW * Math.min(energy, 100) / 100);
        if (filled > 0) {
            g.fill(x, by, x + filled, by + barH, CYAN);
            g.fill(x, by, x + filled, by + 3, CYAN_HI);
        }
        if (!unlimited) {
            int mark = barW * EnergyRules.MIN_ENERGY_TO_FIRE / 100;
            g.fill(x + mark, by, x + mark + 1, by + barH, 0xFFFFFFFF);
        }

        // charge bar (only while holding right click)
        int rowBottom = by + barH + 4;
        if (charging) {
            int held = EnergyRules.stepsFor(chargeTicks);
            boolean capped = held > EnergyRules.maxStepsAffordable(energy, unlimited);
            int w = Math.min(barW, barW * Math.min(chargeTicks, EnergyRules.FULL_CHARGE_TICKS) / EnergyRules.FULL_CHARGE_TICKS);
            g.fill(x - 1, rowBottom - 1, x + barW + 1, rowBottom + 5, 0xFF000000);
            g.fill(x, rowBottom, x + barW, rowBottom + 4, 0xFF10202A);
            g.fill(x, rowBottom, x + w, rowBottom + 4, capped ? 0xFFE0703A : CYAN_HI);
            rowBottom += 9;
        }

        // the slash shape you drew
        g.drawString(mc.font, "Slash shape", x, rowBottom + 2, 0xFFB5BCCB, true);
        g.drawString(mc.font, "[hold G]", x, rowBottom + 12, 0xFF7E8798, true);
        shapePreview(g, shape, x + barW - 40, rowBottom + 1, 36, 20, 0xFFFFD34D);
    }

    // ------------------------------------------------------------------ healing sword panel

    private static void renderHealPanel(GuiGraphics g, Minecraft mc) {
        final int barW = 130, barH = 9;
        int x = mc.getWindow().getGuiScaledWidth() - barW - 10;
        int y = 8;

        List<String> rows = healRows;
        int shown = Math.min(6, rows.size());
        int extra = Math.max(0, healTotal - shown);          // not listed (offline or too many to show)
        int listLines = shown == 0 ? 1 : shown;
        int bottom = y + 56 + listLines * 10 + (extra > 0 && shown > 0 ? 10 : 0) + 3;

        // panel
        g.fill(x - 5, y - 4, x + barW + 5, bottom, 0xB0080A10);
        g.fill(x - 5, y - 4, x + barW + 5, y - 3, CYAN);

        // name and energy
        String right = unlimited ? "UNLIMITED" : String.valueOf(energy);
        g.drawString(mc.font, "Seraph's Grace", x, y, 0xFF9FD8FF, true);
        g.drawString(mc.font, right, x + barW - mc.font.width(right), y, WHITE, true);
        int by = y + 11;
        g.fill(x - 1, by - 1, x + barW + 1, by + barH + 1, 0xFF000000);
        g.fill(x, by, x + barW, by + barH, 0xFF161A24);
        int filled = unlimited ? barW : Math.min(barW, barW * Math.min(energy, 100) / 100);
        if (filled > 0) {
            g.fill(x, by, x + filled, by + barH, CYAN);
            g.fill(x, by, x + filled, by + 3, CYAN_HI);
        }

        // cooldown
        int cy = by + barH + 4;
        boolean ready = healCooldown <= 0;
        String cd = ready ? "Ready" : "Cooldown " + ((healCooldown + 19) / 20) + "s";
        g.drawString(mc.font, cd, x, cy, ready ? 0xFF7CFF9B : 0xFFFFB0A0, true);
        int done = ready ? barW : barW - barW * Math.min(healCooldown, HealSword.COOLDOWN_TICKS) / HealSword.COOLDOWN_TICKS;
        g.fill(x, cy + 10, x + barW, cy + 13, 0xFF161A24);
        g.fill(x, cy + 10, x + done, cy + 13, ready ? 0xFF4CD97B : 0xFFD9705A);

        // who will be healed: name on the left, their hearts on the right (grey = too far away)
        int ly = cy + 17;
        g.drawString(mc.font, "Selected " + healTotal + "  (" + HealSword.ENERGY_PER_PLAYER + " each)", x, ly, 0xFFB5BCCB, true);
        ly += 11;
        if (shown == 0) {
            g.drawString(mc.font, healTotal == 0 ? "Right click a player" : "Selected players offline", x, ly, 0xFF7E8798, true);
            return;
        }
        for (int i = 0; i < shown; i++) {
            String[] part = rows.get(i).split(";", 3);
            if (part.length < 3) continue;
            boolean near = part[0].equals("1");
            String hp = near ? part[1] + " hearts" : "too far";
            int color = near ? 0xFF7CFF9B : 0xFF7E8798;
            String name = part[2].length() > 12 ? part[2].substring(0, 12) : part[2];
            g.drawString(mc.font, name, x, ly, color, true);
            g.drawString(mc.font, hp, x + barW - mc.font.width(hp), ly, color, true);
            ly += 10;
        }
        if (extra > 0) g.drawString(mc.font, "+" + extra + " more", x, ly, 0xFF7E8798, true);
    }
}
