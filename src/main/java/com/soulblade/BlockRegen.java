package com.soulblade;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** Blocks cut by the slash grow back after 10 minutes (or when you leave the world, so nothing is lost). */
public final class BlockRegen {
    private BlockRegen() {}

    public static final int DELAY_TICKS = 10 * 60 * 20;   // 10 minutes

    private record Cut(ServerLevel level, BlockPos pos, BlockState state, int due) {}

    private static final List<Cut> CUTS = new ArrayList<>();

    public static void add(ServerLevel level, BlockPos pos, BlockState state) {
        CUTS.add(new Cut(level, pos.immutable(), state, level.getServer().getTickCount() + DELAY_TICKS));
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 == 0) restore(server.getTickCount());
    }

    public static void restoreAll() {
        restore(Integer.MAX_VALUE);
    }

    private static void restore(int now) {
        List<Cut> due = new ArrayList<>();
        for (Iterator<Cut> it = CUTS.iterator(); it.hasNext(); ) {
            Cut c = it.next();
            if (c.due <= now) { due.add(c); it.remove(); }
        }
        due.sort(Comparator.comparingInt(c -> c.pos.getY()));       // bottom up
        for (Cut c : due) {
            BlockState there = c.level.getBlockState(c.pos);
            // don't overwrite anything you've built there since
            if (there.isAir() || !there.getFluidState().isEmpty()) c.level.setBlock(c.pos, c.state, 2 | 16);
        }
    }
}
