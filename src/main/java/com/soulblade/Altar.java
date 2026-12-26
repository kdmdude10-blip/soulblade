package com.soulblade;

import java.util.Locale;
import java.util.function.Supplier;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Soul Forge (a big anvil block). It makes both swords:
 *   Soulreaver Greatsword = Nether Star + Dragonforged Steel + Wyrmhide Grip
 *   Seraph's Grace        = Golden Apple + Seraph Steel + Seraph Hilt
 * Right click it with each part; they float above it. With all three there the sword goes into your inventory.
 * Sneak + right click with an empty hand takes the parts back.
 */
public final class Altar {
    private Altar() {}

    private static final int REAVER = 0, GRACE = 1;
    private static final String[] SWORD_NAMES = {"Soulreaver Greatsword", "Seraph's Grace"};

    private enum Part {
        STAR(REAVER, "sb_core",     () -> Items.NETHER_STAR,           0.66, 1.62, 0.50, "Nether Star"),
        STEEL(REAVER, "sb_steel",   () -> SoulbladeMod.ENERGY_STEEL,   0.66, 1.40, 0.20, "Dragonforged Steel"),
        GRIP(REAVER, "sb_handle",   () -> SoulbladeMod.ENERGY_HANDLE,  0.66, 1.40, 0.80, "Wyrmhide Grip"),
        APPLE(GRACE, "sb_apple",    () -> Items.GOLDEN_APPLE,          0.66, 1.62, 0.50, "Golden Apple"),
        SSTEEL(GRACE, "sb_ssteel",  () -> SoulbladeMod.MOONLIT_STEEL,  0.66, 1.40, 0.20, "Seraph Steel"),
        SHILT(GRACE, "sb_shilt",    () -> SoulbladeMod.MOONLIT_HANDLE, 0.66, 1.40, 0.80, "Seraph Hilt");

        final int sword;
        final String tag;
        final Supplier<Item> item;
        final double dx, dy, dz;
        final String label;

        Part(int sword, String tag, Supplier<Item> item, double dx, double dy, double dz, String label) {
            this.sword = sword; this.tag = tag; this.item = item;
            this.dx = dx; this.dy = dy; this.dz = dz; this.label = label;
        }

        static Part of(ItemStack s) {
            if (s.isEmpty()) return null;
            for (Part p : values()) if (s.is(p.item.get())) return p;
            return null;
        }
    }

    public static InteractionResult onUse(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        BlockPos pos = hit.getBlockPos();
        if (!level.getBlockState(pos).is(SoulbladeMod.SOUL_ANVIL)) return InteractionResult.PASS;

        ItemStack held = player.getMainHandItem();
        Part part = Part.of(held);
        // on the client, claim the click for forge parts so a golden apple isn't eaten instead
        boolean skull = held.is(Items.WITHER_SKELETON_SKULL);
        if (level.isClientSide()) return part != null || skull ? InteractionResult.SUCCESS : InteractionResult.PASS;

        ServerLevel sl = (ServerLevel) level;
        ServerPlayer sp = (ServerPlayer) player;

        // a Wither Skeleton Skull on the forge calls the boss
        if (skull) {
            if (BossFight.summon(sl, new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5))) {
                if (!sp.getAbilities().instabuild) held.shrink(1);
            } else {
                sp.displayClientMessage(Component.literal("The Swordmaster is already here."), true);
            }
            return InteractionResult.SUCCESS;
        }

        if (part == null) {
            if (held.isEmpty() && sp.isShiftKeyDown()) {
                refund(sl, sp, pos);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        }

        for (Part p : Part.values()) {
            if (p.sword != part.sword && has(sl, pos, p)) {
                sp.displayClientMessage(Component.literal("The forge holds parts for " + SWORD_NAMES[p.sword]
                        + ". Sneak + right click with an empty hand to take them back."), true);
                return InteractionResult.SUCCESS;
            }
        }

        if (has(sl, pos, part)) {
            sp.displayClientMessage(Component.literal(part.label + " is already on the forge."), true);
            return InteractionResult.SUCCESS;
        }

        if (!sp.getAbilities().instabuild) held.shrink(1);
        spawn(sl, pos, part);
        sl.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0f, 1.2f);
        sl.sendParticles(ParticleTypes.END_ROD, pos.getX() + part.dx, pos.getY() + part.dy, pos.getZ() + part.dz,
                8, 0.15, 0.15, 0.15, 0.02);

        int placed = 0;
        for (Part p : Part.values()) if (p.sword == part.sword && has(sl, pos, p)) placed++;

        if (placed == 3) {
            forge(sl, sp, pos, part.sword);
        } else {
            sp.displayClientMessage(Component.literal(SWORD_NAMES[part.sword] + ": " + placed + " / 3 parts placed"), true);
        }
        return InteractionResult.SUCCESS;
    }

    private static void forge(ServerLevel sl, ServerPlayer sp, BlockPos pos, int which) {
        run(sl, center(pos), "kill " + selector(pos, null));

        ItemStack sword = new ItemStack(which == REAVER ? SoulbladeMod.SOUL_GREATSWORD : SoulbladeMod.HEAL_SWORD);
        if (!sp.getInventory().add(sword)) sp.drop(sword, false);

        sl.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0f, 1.4f);
        sl.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5,
                60, 0.4, 0.5, 0.4, 0.12);
        sp.displayClientMessage(Component.literal(SWORD_NAMES[which] + " is forged!"), true);
    }

    private static void refund(ServerLevel sl, ServerPlayer sp, BlockPos pos) {
        int given = 0;
        for (Part p : Part.values()) {
            if (has(sl, pos, p)) {
                run(sl, center(pos), "kill " + selector(pos, p.tag));
                ItemStack back = new ItemStack(p.item.get());
                if (!sp.getInventory().add(back)) sp.drop(back, false);
                given++;
            }
        }
        sp.displayClientMessage(Component.literal(given > 0 ? "Took the parts back." : "Nothing on the forge."), true);
    }

    // ---------- helpers (commands keep this independent of internal entity APIs) ----------

    private static Vec3 center(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5);
    }

    private static String selector(BlockPos pos, String partTag) {
        return String.format(Locale.ROOT,
                "@e[type=minecraft:item_display,tag=sb_altar%s,x=%.3f,y=%.3f,z=%.3f,distance=..0.5]",
                partTag == null ? "" : ",tag=" + partTag,
                pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5);
    }

    private static boolean has(ServerLevel sl, BlockPos pos, Part part) {
        return run(sl, center(pos), "execute if entity " + selector(pos, part.tag)) > 0;
    }

    private static void spawn(ServerLevel sl, BlockPos pos, Part part) {
        String id = BuiltInRegistries.ITEM.getKey(part.item.get()).toString();
        String cmd = String.format(Locale.ROOT,
                "summon minecraft:item_display %.3f %.3f %.3f {item:{id:\"%s\",count:1},item_display:\"none\","
                        + "billboard:\"center\",Tags:[\"sb_altar\",\"%s\"],"
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
                        + "translation:[0f,0f,0f],scale:[0.45f,0.45f,0.45f]}}",
                pos.getX() + part.dx, pos.getY() + part.dy, pos.getZ() + part.dz, id, part.tag);
        run(sl, center(pos), cmd);
    }

    private static int run(ServerLevel level, Vec3 at, String cmd) {
        return Cmd.run(level, at, cmd);
    }
}
