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

    private static final int MAX_NODES = 2500;
    private static final double BREAK_COST = 20.0;   // digging is a last resort

    private record Node(BlockPos pos, double cost, double score) {}

    private static void consider(PriorityQueue<Node> queue, Map<BlockPos, BlockPos> from, Map<BlockPos, Double> best,
                                 Node n, BlockPos next, double extra, BlockPos goal) {
        double cost = n.cost + 1 + extra;
        if (cost >= best.getOrDefault(next, Double.MAX_VALUE)) return;
        best.put(next, cost);
        from.put(next, n.pos);
        queue.add(new Node(next, cost, cost + next.distManhattan(goal)));
    }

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

    /** Walking, hopping and going around come first. She only digs if there is no way there without it. */
    public static List<BlockPos> find(ServerLevel level, BlockPos start, BlockPos goal, boolean canBreak) {
        List<BlockPos> walk = search(level, start, goal, false);
        BlockPos end = walk.isEmpty() ? start : walk.get(walk.size() - 1);
        if (!canBreak || end.distManhattan(goal) <= 3) return walk;
        return search(level, start, goal, true);
    }

    /** A list of places to step, from next to the start up to the goal (or as close as she can get). */
    private static List<BlockPos> search(ServerLevel level, BlockPos start, BlockPos goal, boolean canBreak) {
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

                // 1) walk straight on
                boolean clear = open(level, flat) && open(level, flat.above());
                if (clear && ground(level, flat)) consider(queue, from, best, n, flat, 0, goal);

                // 2) hop up one block
                BlockPos up = flat.above();
                if (open(level, n.pos.above(2)) && open(level, up) && open(level, up.above()) && ground(level, up)) {
                    consider(queue, from, best, n, up, 0.5, goal);
                }

                // 3) drop down up to three blocks
                if (clear && !ground(level, flat)) {
                    for (int drop = 1; drop <= 3; drop++) {
                        BlockPos down = flat.below(drop);
                        if (!open(level, down)) break;
                        if (ground(level, down)) { consider(queue, from, best, n, down, drop * 0.3, goal); break; }
                    }
                }

                // 4) dig through (expensive)
                if (canBreak && !clear && ground(level, flat)) {
                    double extra = room(level, flat, true);
                    if (extra >= 0) consider(queue, from, best, n, flat, extra, goal);
                }
            }
        }

        List<BlockPos> path = new ArrayList<>();
        for (BlockPos p = closest; p != null && !p.equals(start); p = from.get(p)) path.add(p);
        Collections.reverse(path);
        return path;
    }
}
