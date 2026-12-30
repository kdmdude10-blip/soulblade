package com.soulblade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Route finding. Walking costs 1 per block and breaking a block costs extra, so she goes around when the detour
 * is short and digs through when it is long. She never paths through lava or fire.
 */
public final class CompanionPath {
    private CompanionPath() {}

    private static final int MAX_NODES = 1500;
    private static final double BREAK_COST = 5.0;

    private record Node(BlockPos pos, double cost, double score) {}

    public static boolean open(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.is(Blocks.FIRE) || s.is(Blocks.LAVA) || s.is(Blocks.SOUL_FIRE)) return false;
        return s.getCollisionShape(level, p).isEmpty();
    }

    public static boolean breakable(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        float hardness = s.getDestroySpeed(level, p);
        return !s.isAir() && s.getFluidState().isEmpty() && !s.hasBlockEntity()
                && hardness >= 0 && hardness <= 5.0f && !s.is(SoulbladeMod.SOUL_ANVIL);
    }

    private static boolean ground(ServerLevel level, BlockPos p) {
        return !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()
                || !level.getBlockState(p).getFluidState().isEmpty();
    }

    /** Extra cost of standing at p (feet and head), or -1 if impossible. */
    private static double room(ServerLevel level, BlockPos p, boolean canBreak) {
        double cost = 0;
        for (BlockPos cell : new BlockPos[]{p, p.above()}) {
            if (open(level, cell)) continue;
            if (!canBreak || !breakable(level, cell)) return -1;
            cost += BREAK_COST;
        }
        return cost;
    }

    /** A list of places to step, from next to the start up to the goal (or as close as she can get). */
    public static List<BlockPos> find(ServerLevel level, BlockPos start, BlockPos goal, boolean canBreak) {
        PriorityQueue<Node> queue = new PriorityQueue<>((a, b) -> Double.compare(a.score, b.score));
        Map<BlockPos, BlockPos> from = new HashMap<>();
        Map<BlockPos, Double> best = new HashMap<>();
        queue.add(new Node(start, 0, start.distManhattan(goal)));
        best.put(start, 0.0);
        BlockPos closest = start;
        int looked = 0;
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

        while (!queue.isEmpty() && looked++ < MAX_NODES) {
            Node n = queue.poll();
            if (n.pos.distManhattan(goal) < closest.distManhattan(goal)) closest = n.pos;
            if (n.pos.distManhattan(goal) <= 1) { closest = n.pos; break; }
            for (int[] side : sides) {
                BlockPos flat = n.pos.offset(side[0], 0, side[1]);
                BlockPos next = null;
                double extra = room(level, flat, canBreak);
                if (extra >= 0 && ground(level, flat)) {
                    next = flat;
                } else {
                    BlockPos up = flat.above();
                    double upCost = room(level, up, canBreak);
                    if (upCost >= 0 && ground(level, up) && open(level, n.pos.above(2))) {
                        next = up;
                        extra = upCost + 0.5;
                    } else if (open(level, flat) && open(level, flat.above())) {
                        for (int drop = 1; drop <= 3; drop++) {
                            BlockPos down = flat.below(drop);
                            if (!open(level, down)) break;
                            if (ground(level, down)) { next = down; extra = drop * 0.3; break; }
                        }
                    }
                }
                if (next == null) continue;
                double cost = n.cost + 1 + extra;
                if (cost >= best.getOrDefault(next, Double.MAX_VALUE)) continue;
                best.put(next, cost);
                from.put(next, n.pos);
                queue.add(new Node(next, cost, cost + next.distManhattan(goal)));
            }
        }

        List<BlockPos> path = new ArrayList<>();
        for (BlockPos p = closest; p != null && !p.equals(start); p = from.get(p)) path.add(p);
        Collections.reverse(path);
        return path;
    }
}
