package net.cama.livelylighting.client.bloom;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.cama.livelylighting.client.dynamic.LightColors;
import net.cama.livelylighting.client.gl.PixelUnpacking;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Which blocks round the camera give light, for the {@link Bloom}: a 3D texture with a {@link LampCells cell} a block. The bloom
 * finds the block a pixel shows from the picture's depth and looks it up here.
 *
 * <p>The texture wraps: a block's cell is its place modulo the texture's size, so a camera that moves changes only the sections
 * that came into the window and those that left it. A worker looks at every section of the window (by its palette first, so one
 * without a light costs a few comparisons) and hands over those that differ from what the texture holds. Between two such looks
 * it looks at the sections in which a block changed. The render thread uploads what it is handed and only then moves the window
 * it reports, so the two always agree.
 *
 * <p>Nothing is built, uploaded or bound while the bloom is off.
 */
final class EmitterVolume {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final int SX = 256, SY = 128, SZ = 256;
    private static final int NX = SX / 16, NY = SY / 16, NZ = SZ / 16;
    /** Client ticks: all of it is looked at every so many, for chunks arrive, and what changed at most every so many. */
    private static final int LOOK_TICKS = 20, LEAST_TICKS = 3;
    /** With more sections changed than this, all of them are looked at. */
    private static final int MOST_CHANGED = 256;
    private static final long NEVER = Long.MIN_VALUE / 2;
    private static final int NONE = Integer.MIN_VALUE;

    /** What is in a section: its cells as the texture takes them (x fastest, then y, then z), if any gives light, and its screens. */
    private record Section(short @Nullable [] cells, int emitters, long[] screens) {
        static final Section NOTHING = new Section(null, 0, new long[0]);
    }

    private record Update(int slot, short @Nullable [] cells) {}

    /** A finished look at the window: its corner, what changed in the texture and the screens in it. */
    private record Look(int epoch, int x, int y, int z, List<Update> updates, int emitters, long[] screens) {}

    // the client thread
    private static @Nullable ClientLevel lookedAt;
    private static @Nullable Object lookedScreens, lookedModels;
    private static int lookedColors;
    private static int sectionX = NONE, sectionY, sectionZ;
    /** Counted here, for the world's time may stand still. */
    private static long ticks, lastLook = NEVER, lastWholeLook = NEVER;
    private static @Nullable CompletableFuture<Void> looking;
    private static volatile boolean wanted;
    private static final LongSet changed = new LongOpenHashSet();
    /** Another number whenever what the texture holds is void: another world, other colors, the bloom switched off and on. */
    private static volatile int epoch;
    private static int windowX = NONE, windowY, windowZ;

    // the worker: what the texture holds once every look handed over is uploaded
    private static final Section[] held = new Section[NX * NY * NZ];
    private static int heldEpoch = -1;
    private static final short[] reading = new short[4096];

    private static final ConcurrentLinkedQueue<Look> finished = new ConcurrentLinkedQueue<>();

    // the render thread
    private static int texture, textureEpoch = -1;
    private static ShortBuffer upload;
    private static @Nullable Look shown;
    private static volatile long looks, uploads;
    private static volatile double lastLookMs;

    private EmitterVolume() {}

    /** A block changed: when it is in the window, its section is looked at again within a few ticks. */
    static void blockChanged(int x, int y, int z) {
        if (!wanted || windowX == NONE) return;
        if (x < windowX || y < windowY || z < windowZ || x >= windowX + SX || y >= windowY + SY || z >= windowZ + SZ) return;
        synchronized (changed) {
            changed.add(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
        }
    }

    /** Once a client tick: starts a look at the window when one is due. */
    static void tick(@Nullable ClientLevel level, boolean on) {
        if (level == null || !on) {
            if (wanted) {
                wanted = false;
                startOver();
                ScreenGlows.clear();
            }
            return;
        }
        wanted = true;
        ticks++;
        int colors = LightColors.version() * 31 + LightCalculator.definitionsVersion();
        Object screens = ScreenGlows.configKey(), models = LampMasks.version();
        if (lookedModels != models) {
            LampMasks.forget();
            Shine.forget();
        }
        if (lookedAt != level || lookedColors != colors || lookedScreens != screens || lookedModels != models) {
            lookedAt = level;
            lookedColors = colors;
            lookedScreens = screens;
            lookedModels = models;
            LampCells.forget();
            ItemGlows.forget();
            MovingLamps.forget();
            startOver();
        }
        // the next look comes when this one was taken: while nothing is drawn nobody takes them
        if (looking != null && !looking.isDone() || !finished.isEmpty()) return;
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        int sx = Mth.floor(camera.x) >> 4, sy = Mth.floor(camera.y) >> 4, sz = Mth.floor(camera.z) >> 4;
        boolean moved = sx != sectionX || sy != sectionY || sz != sectionZ, whole = moved || ticks - lastWholeLook >= LOOK_TICKS;
        long[] sections = null;
        synchronized (changed) {
            if (!whole) {
                if (changed.isEmpty() || ticks - lastLook < LEAST_TICKS) return;
                if (changed.size() <= MOST_CHANGED) sections = changed.toLongArray();
            }
            changed.clear();
        }
        long[] only = sections;
        sectionX = sx;
        sectionY = sy;
        sectionZ = sz;
        int cx = sx - NX / 2, cy = sy - NY / 2, cz = sz - NZ / 2;
        windowX = cx << 4;
        windowY = cy << 4;
        windowZ = cz << 4;
        lastLook = ticks;
        if (only == null) lastWholeLook = ticks;
        int forEpoch = epoch;
        looking = CompletableFuture.runAsync(() -> {
            try {
                look(level, forEpoch, cx, cy, cz, only);
            } catch (RuntimeException e) {
                LOGGER.warn("The bloom could not look for light sources and keeps those it knows", e);
            }
        });
    }

    private static void startOver() {
        epoch++;
        finished.clear();
        sectionX = NONE;
        windowX = NONE;
        lastLook = lastWholeLook = NEVER;
    }

    /** {@code only}: the sections to look at, null for all. */
    private static void look(ClientLevel level, int forEpoch, int cx0, int cy0, int cz0, long @Nullable [] only) {
        long started = System.nanoTime();
        if (heldEpoch != forEpoch) {
            // the texture is cleared for a new epoch before anything of it is uploaded
            Arrays.fill(held, null);
            heldEpoch = forEpoch;
        }
        List<Update> updates = new ArrayList<>();
        if (only != null) {
            for (long section : only) {
                int cx = SectionPos.x(section), cy = SectionPos.y(section), cz = SectionPos.z(section);
                LevelChunkSection[] column = column(level, cx, cz);
                if (column != null) lookAt(column, level, cx, cy, cz, updates);
            }
        } else {
            for (int cx = cx0; cx < cx0 + NX; cx++) {
                for (int cz = cz0; cz < cz0 + NZ; cz++) {
                    LevelChunkSection[] column = column(level, cx, cz);
                    for (int cy = cy0; cy < cy0 + NY && column != null; cy++) lookAt(column, level, cx, cy, cz, updates);
                }
            }
        }
        int emitters = 0;
        LongArrayList screens = new LongArrayList();
        for (Section section : held) {
            if (section == null) continue;
            emitters += section.emitters;
            for (long screen : section.screens) if (screens.size() < ScreenGlows.MAX_NOTED) screens.add(screen);
        }
        looks++;
        lastLookMs = (System.nanoTime() - started) / 1.0e6;
        finished.add(new Look(forEpoch, cx0 << 4, cy0 << 4, cz0 << 4, updates, emitters, screens.toLongArray()));
    }

    /** Null when it can't be read now, for the world changes under the look: it stays as the texture has it until the next one. */
    private static LevelChunkSection @Nullable [] column(ClientLevel level, int cx, int cz) {
        try {
            ChunkAccess chunk = level.getChunk(cx, cz, ChunkStatus.FULL, false);
            return chunk instanceof LevelChunk full ? full.getSections() : new LevelChunkSection[0];
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Adds the section to the updates when the texture holds something else. */
    private static void lookAt(LevelChunkSection[] column, ClientLevel level, int cx, int cy, int cz, List<Update> updates) {
        int slot = ((cz & NZ - 1) * NY + (cy & NY - 1)) * NX + (cx & NX - 1), inColumn = cy - level.getMinSection();
        Section before = held[slot] == null ? Section.NOTHING : held[slot], now = Section.NOTHING;
        if (inColumn >= 0 && inColumn < column.length) {
            try {
                now = read(column[inColumn], level, cx << 4, cy << 4, cz << 4, before);
            } catch (RuntimeException e) {
                // it changed under the look and stays as the texture has it until the next one
                return;
            }
        }
        held[slot] = now == Section.NOTHING ? null : now;
        if (now.cells != before.cells) updates.add(new Update(slot, now.cells));
    }

    /** The section whose lowest corner is at {@code x0, y0, z0}. Its cells are the same object as before when they are the same. */
    private static Section read(@Nullable LevelChunkSection section, ClientLevel level, int x0, int y0, int z0, Section before) {
        if (section == null || section.hasOnlyAir() || !section.maybeHas(state -> LampCells.cellOf(state) != 0)) return Section.NOTHING;
        LongArrayList screens = new LongArrayList();
        int emitters = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    short cell = LampCells.cellAt(section.getBlockState(x, y, z), level, x0 + x, y0 + y, z0 + z);
                    if (cell == LampCells.SCREEN) {
                        if (screens.size() < ScreenGlows.MAX_NOTED) screens.add(BlockPos.asLong(x0 + x, y0 + y, z0 + z));
                        cell = 0;
                    }
                    if (LampCells.isEmitter(cell)) emitters++;
                    reading[(z * 16 + y) * 16 + x] = cell;
                }
            }
        }
        if (emitters == 0) return screens.isEmpty() ? Section.NOTHING : new Section(null, 0, screens.toLongArray());
        return new Section(Arrays.equals(reading, before.cells) ? before.cells : reading.clone(), emitters, screens.toLongArray());
    }

    /**
     * Uploads what the worker handed over and binds the texture to a unit. False while it holds nothing. For the render thread,
     * inside the bloom's saved GL state.
     */
    static boolean bind(int unit) {
        if (!wanted) return false;
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
        int now = epoch;
        if (textureEpoch != now) {
            shown = null;
            ScreenGlows.clear();
            if (finished.isEmpty() && texture != 0) return false;
            clear();
            textureEpoch = now;
        }
        GL11C.glBindTexture(GL12C.GL_TEXTURE_3D, texture);
        for (Look look = finished.poll(); look != null; look = finished.poll()) {
            if (look.epoch != now) continue;
            if (!look.updates.isEmpty()) PixelUnpacking.plain();
            for (Update update : look.updates) {
                upload.clear();
                upload.put(update.cells != null ? update.cells : new short[4096]).flip();
                GL12C.glTexSubImage3D(GL12C.GL_TEXTURE_3D, 0, update.slot % NX << 4, update.slot / NX % NY << 4, update.slot / (NX * NY) << 4,
                        16, 16, 16, GL11C.GL_RGBA, GL12C.GL_UNSIGNED_SHORT_4_4_4_4, upload);
                uploads++;
            }
            ScreenGlows.noted(look.screens);
            shown = look;
        }
        return shown != null;
    }

    /** Fills the texture with nothing, and makes it when there is none. */
    private static void clear() {
        boolean make = texture == 0;
        if (make) {
            texture = GL11C.glGenTextures();
            upload = MemoryUtil.memAllocShort(4096);
        }
        GL11C.glBindTexture(GL12C.GL_TEXTURE_3D, texture);
        if (make) {
            GL11C.glTexParameteri(GL12C.GL_TEXTURE_3D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
            GL11C.glTexParameteri(GL12C.GL_TEXTURE_3D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
            GL11C.glTexParameteri(GL12C.GL_TEXTURE_3D, GL12C.GL_TEXTURE_MAX_LEVEL, 0);
        }
        PixelUnpacking.plain();
        ByteBuffer nothing = MemoryUtil.memCalloc(SX * SY * SZ * 2);
        try {
            GL12C.glTexImage3D(GL12C.GL_TEXTURE_3D, 0, GL11C.GL_RGBA4, SX, SY, SZ, 0, GL11C.GL_RGBA, GL12C.GL_UNSIGNED_SHORT_4_4_4_4, nothing);
        } finally {
            MemoryUtil.memFree(nothing);
        }
    }

    /** Whether the worker found something that the next {@link #bind} uploads. */
    static boolean hasNews() {
        return !finished.isEmpty();
    }

    /** Gives the texture back, once the bloom is off. Render thread. */
    static void free() {
        if (texture == 0) return;
        GL11C.glDeleteTextures(texture);
        MemoryUtil.memFree(upload);
        texture = 0;
        upload = null;
        shown = null;
        if (looking == null || looking.isDone()) Arrays.fill(held, null);
    }

    /** The corner of the window the texture holds, relative to the camera, after {@link #bind} said true. */
    static Vec3 corner(Vec3 camera) {
        return new Vec3(shown.x - camera.x, shown.y - camera.y, shown.z - camera.z);
    }

    /** How many light sources are in the window. */
    static int emitters() {
        return wanted && shown != null ? shown.emitters : 0;
    }

    static String stats() {
        return String.format(Locale.ROOT, "%d light sources in view, %d looks (%.2f ms the last), %d section uploads", emitters(), looks, lastLookMs, uploads);
    }

    static void levelUnloaded() {
        lookedAt = null;
        startOver();
        ScreenGlows.clear();
    }
}
