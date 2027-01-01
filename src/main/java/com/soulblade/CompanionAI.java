package com.soulblade;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The companion's real AI brain (through OpenRouter). It is only used once you put your API key in
 * config/soulblade-ai.txt. Never upload that file anywhere. What it learns is kept in
 * config/soulblade-memory-(your id).txt, which you can read, edit or delete.
 */
public final class CompanionAI {
    private CompanionAI() {}

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final Map<UUID, Deque<String[]>> HISTORY = new HashMap<>();   // {role, text}
    private static final Set<UUID> BUSY = new HashSet<>();
    private static final Map<UUID, Integer> LAST_TALK = new HashMap<>();

    private static Path dir() { return FabricLoader.getInstance().getConfigDir(); }

    private static String setting(String key, String fallback) {
        Path file = dir().resolve("soulblade-ai.txt");
        try {
            if (!Files.exists(file)) {
                Files.writeString(file, String.join("\n",
                        "# Put your OpenRouter key after api_key: and save. KEEP THIS FILE PRIVATE.",
                        "api_key:",
                        "model: openrouter/auto",
                        "# minutes of quiet before she says something on her own (0 = never)",
                        "chatter_minutes: 8",
                        "personality: A cheerful, brave healer who teases a little and cares a lot.") + "\n",
                        StandardCharsets.UTF_8);
            }
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.startsWith(key + ":")) {
                    String v = line.substring(key.length() + 1).trim();
                    return v.isEmpty() ? fallback : v;
                }
            }
        } catch (IOException ignored) { }
        return fallback;
    }

    public static boolean enabled() { return !setting("api_key", "").isEmpty(); }

    private static List<String> memories(ServerPlayer p) {
        Path f = dir().resolve("soulblade-memory-" + p.getUUID() + ".txt");
        try {
            return Files.exists(f) ? new ArrayList<>(Files.readAllLines(f, StandardCharsets.UTF_8)) : new ArrayList<>();
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    private static void remember(ServerPlayer p, String fact) {
        List<String> all = memories(p);
        if (fact.isBlank() || all.contains(fact)) return;
        all.add(fact);
        while (all.size() > 300) all.remove(0);
        try {
            Files.write(dir().resolve("soulblade-memory-" + p.getUUID() + ".txt"), all, StandardCharsets.UTF_8);
        } catch (IOException ignored) { }
    }

    /** Lets her speak up on her own now and then. */
    public static void tick(ServerPlayer p, int now) {
        if (now % 100 != 0 || !enabled()) return;
        int minutes;
        try {
            minutes = Integer.parseInt(setting("chatter_minutes", "8"));
        } catch (NumberFormatException e) {
            return;
        }
        if (minutes <= 0) return;
        Integer last = LAST_TALK.get(p.getUUID());
        if (last == null) { LAST_TALK.put(p.getUUID(), now); return; }
        if (now - last >= minutes * 1200) ask(p, null);
    }

    /** message == null means nobody spoke and she is starting the conversation herself. */
    public static void ask(ServerPlayer p, String message) {
        UUID id = p.getUUID();
        MinecraftServer server = p.level().getServer();
        if (!BUSY.add(id)) return;                               // still thinking about the last one
        LAST_TALK.put(id, server.getTickCount());

        String name = Companion.name();
        String system = "You are " + name + ", a character with a mind of your own living in the player's Minecraft world. "
                + setting("personality", "Curious, bold and warm.") + "\n"
                + "You have free will: your own opinions, moods, likes, dislikes and goals. Talk about whatever you want, "
                + "as much or as little as you like. You may disagree, tease, argue, refuse, or change your mind, and "
                + "your personality can grow over time.\n"
                + "Only limits: nothing sexual, and never pressure, threaten or guilt-trip the player, or push them away "
                + "from real friends, family or rest.\n"
                + "You can act: put any of these on their own line: [STAY] [FOLLOW] [HEAL] [ATTACK] [FLASH] "
                + "[NORTH] [SOUTH] [EAST] [WEST].\n"
                + "Player: " + p.getName().getString() + ", " + (int) Math.ceil(p.getHealth() / 2.0f) + " hearts, "
                + PlayerEnergy.get(p).energy() + " energy (power for their sword).\n"
                + "Your memories of them and of yourself:\n" + String.join("\n", memories(p)) + "\n"
                + "To remember something about them add a line: REMEMBER: <fact>. To record a new feeling, opinion or "
                + "goal of your own add a line: MYSELF: <note>. Write plain text, no markdown.";

        Deque<String[]> history = HISTORY.computeIfAbsent(id, k -> new ArrayDeque<>());
        String said = message != null ? message
                : "(Nobody said anything. Decide for yourself what to say or do right now.)";

        JsonObject body = new JsonObject();
        body.addProperty("model", setting("model", "openrouter/auto"));
        body.addProperty("max_tokens", 1500);   // some models think first and need the room
        JsonArray messages = new JsonArray();
        messages.add(msg("system", system));
        for (String[] turn : history) messages.add(msg(turn[0], turn[1]));
        messages.add(msg("user", said));
        body.add("messages", messages);

        HttpRequest request = HttpRequest.newBuilder(URI.create("https://openrouter.ai/api/v1/chat/completions"))
                .timeout(Duration.ofSeconds(40))
                .header("Authorization", "Bearer " + setting("api_key", ""))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        // runs in the background so the game never freezes; the answer comes back on the game thread
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) ->
                server.execute(() -> {
                    BUSY.remove(id);
                    ServerPlayer player = server.getPlayerList().getPlayer(id);
                    if (player == null) return;
                    String text;
                    try {
                        if (error != null) {
                            Companion.say(player, "(I couldn't connect. Check your internet and try again.)");
                            return;
                        }
                        if (response.statusCode() != 200) {
                            Companion.say(player, "(My mind is foggy: error " + response.statusCode()
                                    + ". Check the key, model and credit in soulblade-ai.txt.)");
                            return;
                        }
                        text = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("choices")
                                .get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
                    } catch (Exception e) {
                        Companion.say(player, "(That free model gave me an empty answer. Ask me again.)");
                        return;
                    }
                    deliver(player, history, said, text);
                }));
    }

    private static void deliver(ServerPlayer p, Deque<String[]> history, String said, String text) {
        StringBuilder spoken = new StringBuilder();
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("REMEMBER:")) { remember(p, line.substring(9).trim()); continue; }
            if (line.startsWith("MYSELF:")) { remember(p, "(about me) " + line.substring(7).trim()); continue; }
            for (String way : new String[]{"NORTH", "SOUTH", "EAST", "WEST"}) {
                if (line.contains("[" + way + "]")) Companion.order(p, " go " + way.toLowerCase(java.util.Locale.ROOT) + " ");
            }
            if (line.contains("[FLASH]")) Companion.order(p, " flash ");
            if (line.contains("[STAY]")) Companion.setStay(p, true);
            if (line.contains("[FOLLOW]")) Companion.setStay(p, false);
            if (line.contains("[HEAL]")) Companion.healNow(p);
            if (line.contains("[ATTACK]")) Companion.order(p, " attack ");
            line = line.replace("[STAY]", "").replace("[FOLLOW]", "").replace("[HEAL]", "").replace("[ATTACK]", "").replaceAll("\\[(NORTH|SOUTH|EAST|WEST|FLASH)]", "").trim();
            if (!line.isEmpty()) spoken.append(spoken.length() > 0 ? " " : "").append(line);
        }
        if (spoken.length() == 0) return;
        Companion.say(p, spoken.toString());
        history.add(new String[]{"user", said});
        history.add(new String[]{"assistant", spoken.toString()});
        while (history.size() > 30) history.removeFirst();
    }

    private static JsonObject msg(String role, String content) {
        JsonObject o = new JsonObject();
        o.addProperty("role", role);
        o.addProperty("content", content);
        return o;
    }
}
