package com.soulblade;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Passive energy recovery: normal, faster when you stand still for 5 seconds, fastest while sleeping. */
public final class Recovery {
    private Recovery() {}

    private static final Map<UUID, Vec3> LAST = new HashMap<>();
    private static final Map<UUID, Integer> STILL = new HashMap<>();

    public static void tick(MinecraftServer server) {
        int t = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            Vec3 pos = p.position();
            Vec3 last = LAST.put(id, pos);
            boolean moved = last == null || last.distanceToSqr(pos) > 0.0004;
            int still = moved ? 0 : STILL.getOrDefault(id, 0) + 1;
            STILL.put(id, still);

            int interval;
            if (p.isSleeping()) interval = EnergyRules.REGEN_SLEEP_INTERVAL_TICKS;
            else if (still >= EnergyRules.STILL_TICKS_NEEDED) interval = EnergyRules.REGEN_STILL_INTERVAL_TICKS;
            else interval = EnergyRules.REGEN_INTERVAL_TICKS;

            if (t % interval == 0) PlayerEnergy.regen(p);
        }
        LAST.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        STILL.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }
}
