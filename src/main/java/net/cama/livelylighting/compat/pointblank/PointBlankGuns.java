package net.cama.livelylighting.compat.pointblank;

import com.mojang.logging.LogUtils;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lights mounted on Vic's Point Blank guns (0.12.1), by reflection and by the guns' own tag (Lively Lighting compiles against no
 * Point Blank). A gun keeps its attachments in its tag as a list {@code as} of {@code {id: "pointblank:<name>", rmv: 1b}}, nested
 * for an attachment that holds others (the M16A3 kit); an item definition keyed to that tag lights the gun while one is there
 * ({@code "item_id": "regex:pointblank:.*"}, {@code "nbt": {"as":[{"id":"pointblank:tactical_light","on":true}]}}).
 *
 * <p>An attachment is <em>switchable</em> when a definition asks its compound for {@code on}: the swap-hands key with such a gun
 * in the main hand switches it ({@code GunLightKeys} on the client, which takes the key before Point Blank swallows it for a gun
 * that can't go in the off hand; the server flips {@code on} in the attachment's compound here). The flag stays with the
 * attachment when it is taken off and put on again (Point Blank copies an attachment's tag both ways). Nothing at all without
 * Point Blank.
 */
public final class PointBlankGuns {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    public static final boolean LOADED = ModList.get().isLoaded("pointblank");
    /** How deep attachment lists are searched: the gun's own and one attachment's (a kit's). */
    private static final int MAX_DEPTH = 3;

    @Nullable
    private static Class<?> gunClass;
    private static boolean broken;

    private static volatile int switchableVersion = -1;
    private static volatile Set<String> switchable = Set.of();

    private PointBlankGuns() {}

    /** Whether a stack is one of Point Blank's guns. */
    public static boolean isGun(ItemStack stack) {
        if (!LOADED || broken || stack.isEmpty()) return false;
        Class<?> c = gunClass;
        if (c == null) {
            try {
                c = gunClass = Class.forName("com.vicmatskiv.pointblank.item.GunItem", false, PointBlankGuns.class.getClassLoader());
            } catch (ReflectiveOperationException | LinkageError e) {
                broken = true;
                LOGGER.warn("Lively Lighting: Point Blank's guns not found ({}); no switch for gun lights", e.toString());
                return false;
            }
        }
        return c.isInstance(stack.getItem());
    }

    /** The attachment ids whose compound an item definition asks for {@code on}: the ones the swap-hands key switches. */
    public static Set<String> switchable() {
        int version = LightCalculator.definitionsVersion();
        if (version != switchableVersion) {
            Set<String> ids = new HashSet<>();
            for (CompoundTag required : LightCalculator.requiredTags()) collect(required, ids, 0);
            switchable = Set.copyOf(ids);
            switchableVersion = version;
        }
        return switchable;
    }

    private static void collect(CompoundTag tag, Set<String> ids, int depth) {
        if (depth > MAX_DEPTH || !tag.contains("as", Tag.TAG_LIST)) return;
        ListTag list = tag.getList("as", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag a = list.getCompound(i);
            if (a.contains("id", Tag.TAG_STRING) && a.contains("on")) ids.add(a.getString("id"));
            collect(a, ids, depth + 1);
        }
    }

    /** The compound of a switchable attachment mounted in this tag (the first found), null for none. */
    @Nullable
    public static CompoundTag switchableIn(@Nullable CompoundTag tag) {
        if (tag == null) return null;
        Set<String> ids = switchable();
        return ids.isEmpty() ? null : find(tag, ids, 0);
    }

    @Nullable
    private static CompoundTag find(CompoundTag tag, Set<String> ids, int depth) {
        if (depth > MAX_DEPTH || !tag.contains("as", Tag.TAG_LIST)) return null;
        ListTag list = tag.getList("as", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag a = list.getCompound(i);
            if (ids.contains(a.getString("id"))) return a;
            CompoundTag nested = find(a, ids, depth + 1);
            if (nested != null) return nested;
        }
        return null;
    }

    /** A burst of switches a player may send, then one every {@link #REFILL_TICKS} ticks. */
    private static final int BURST = 3;
    private static final int REFILL_TICKS = 4;

    private static final class Bucket {
        int tokens = BURST;
        long lastTick;
    }

    private static final Map<UUID, Bucket> BUCKETS = new ConcurrentHashMap<>();
    private static long lastNothingWarn = Long.MIN_VALUE / 2;

    /**
     * A player's client asked to switch the light on the gun in its main hand (server thread). The message is a client's word: the
     * gun is the server's own copy of the player's main hand, and the tag is replaced by a changed copy (Point Blank keys caches
     * by the tag), which the inventory sync carries to every client.
     */
    public static void serverSwitch(ServerPlayer player) {
        if (player == null || !LOADED || !allow(player)) return;
        ItemStack gun = player.getMainHandItem();
        if (!isGun(gun) || gun.getTag() == null) return;
        CompoundTag copy = gun.getTag().copy();
        CompoundTag light = switchableIn(copy);
        if (light == null) {
            // the client found a switchable light (its own definitions) and this server none: say so, once in a while (0.12.2)
            long now = player.level().getGameTime();
            if (now - lastNothingWarn > 6000) {
                lastNothingWarn = now;
                LOGGER.warn("Lively Lighting: {} asked to switch the light on {}, but nothing mounted on it is switchable on this server "
                        + "(switchable here: {}; the item definitions in config/livelylighting/item_definitions that ask an attachment for \"on\" "
                        + "make one switchable)", player.getGameProfile().getName(), gun.getItem(), switchable());
            }
            return;
        }
        boolean on = !light.getBoolean("on");
        light.putBoolean("on", on);
        gun.setTag(copy);
        player.level().playSound(null, player.getX(), player.getEyeY(), player.getZ(), SoundEvents.LEVER_CLICK, SoundSource.PLAYERS,
                0.4f, on ? 1.6f : 1.2f);
    }

    private static boolean allow(ServerPlayer player) {
        long now = player.level().getGameTime();
        Bucket b = BUCKETS.computeIfAbsent(player.getUUID(), id -> {
            Bucket nb = new Bucket();
            nb.lastTick = now;
            return nb;
        });
        synchronized (b) {
            long passed = now - b.lastTick;
            if (passed > 0) {
                b.tokens = (int) Math.min(BURST, b.tokens + passed / REFILL_TICKS);
                if (passed / REFILL_TICKS > 0) b.lastTick = now - passed % REFILL_TICKS;
            }
            if (b.tokens <= 0) return false;
            b.tokens--;
        }
        if (BUCKETS.size() > 256) {
            for (Iterator<Bucket> it = BUCKETS.values().iterator(); it.hasNext(); ) {
                if (now - it.next().lastTick > 1200) it.remove();
            }
        }
        return true;
    }
}
