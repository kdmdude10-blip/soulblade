package com.soulblade;

import java.util.Locale;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Small helpers for running vanilla commands from code (used for gold particles and the forge's floating parts). */
public final class Cmd {
    private Cmd() {}

    private static boolean dustWorks = true;

    public static CommandSourceStack source(ServerLevel level, Vec3 at) {
        return level.getServer().createCommandSourceStack()
                .withLevel(level).withPosition(at).withSuppressedOutput();
    }

    public static int exec(ServerLevel level, CommandSourceStack src, String cmd) {
        try {
            return level.getServer().getCommands().getDispatcher().execute(cmd, src);
        } catch (Exception e) {
            return 0;
        }
    }

    public static int run(ServerLevel level, Vec3 at, String cmd) {
        return exec(level, source(level, at), cmd);
    }

    /** A puff of gold dust (count particles spread around the point). Falls back to gold sparkles if the dust command isn't accepted. */
    public static void goldDust(ServerLevel level, CommandSourceStack src, double x, double y, double z,
                                float r, float g, float b, float scale, int count, double spread) {
        if (dustWorks) {
            String cmd = String.format(Locale.ROOT,
                    "particle minecraft:dust{color:[%.2f,%.2f,%.2f],scale:%.2f} %.3f %.3f %.3f %.2f %.2f %.2f 0 %d force",
                    r, g, b, scale, x, y, z, spread, spread, spread, count);
            if (exec(level, src, cmd) > 0) return;
            dustWorks = false;
        }
        level.sendParticles(ParticleTypes.WAX_ON, x, y, z, count, spread, spread, spread, 0.0);
    }
}
