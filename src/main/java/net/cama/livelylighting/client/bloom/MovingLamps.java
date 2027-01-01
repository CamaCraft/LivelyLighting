package net.cama.livelylighting.client.bloom;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import net.cama.livelylighting.client.gl.PixelUnpacking;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The bloom's light sources on what moves, Valkyrien Skies ships and Create contraptions, and behind Immersive Portals'
 * portals. Their blocks are not where they are drawn, so the {@link EmitterVolume} never holds their lamps. Each of the nearest that carry any gets a box of {@link LampCells
 * cells} round its lamps, in its own block grid, in a texture of their own. The first pass turns a pixel's place into that grid.
 *
 * <p>One that moves or turns costs no more than its matrix. Its box is made anew only when it is another one than before, and
 * every carrier is looked at again now and then, or soon when one of its lamps changed. A ship's blocks are looked at by a worker.
 */
final class MovingLamps {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final int SLOTS = 12, SIZE = 64;
    /** From the camera to a carrier's nearest side. */
    private static final double REACH = 160;
    /** Ticks between two searches for carriers, and between two looks at one. A large one's box follows the camera. */
    private static final int SEARCH_TICKS = 10, LOOK_TICKS = 40, LARGE_LOOK_TICKS = 10, CHANGED_LOOK_TICKS = 3, LOOKS_A_TICK = 4;
    /** After an error. */
    private static final int PAUSE_TICKS = 1200;
    private static final int MOST_CELLS_A_FRAME = 2 * SIZE * SIZE * SIZE;
    private static final long NEVER = Long.MIN_VALUE / 2;

    /** The cells of a box in a carrier's block grid, x fastest, then y, then z. */
    private record Box(int x, int y, int z, int sx, int sy, int sz, short[] cells, int lamps) {
        boolean sameAs(@Nullable Box other) {
            return other != null && x == other.x && y == other.y && z == other.z && sx == other.sx && sy == other.sy && sz == other.sz
                    && Arrays.equals(cells, other.cells);
        }
    }

    /** The lamps found on a carrier. */
    private static final class Found {
        private final List<BlockPos> places = new ArrayList<>();
        private final ShortArrayList cells = new ShortArrayList();

        void add(BlockPos place, short cell) {
            places.add(place);
            cells.add(cell);
        }

        /** Leaves out what lies outside the cube that starts here. */
        void keep(int x, int y, int z) {
            for (int i = places.size() - 1; i >= 0; i--) {
                BlockPos place = places.get(i);
                int px = place.getX() - x, py = place.getY() - y, pz = place.getZ() - z;
                if ((px | py | pz) >= 0 && px < SIZE && py < SIZE && pz < SIZE) continue;
                places.remove(i);
                cells.removeShort(i);
            }
        }

        /** The box round them, or as much of it round a place as fits. */
        @Nullable Box box(double nearX, double nearY, double nearZ) {
            if (places.isEmpty()) return null;
            BoundingBox all = BoundingBox.encapsulatingPositions(places).orElseThrow();
            int x = start(all.minX(), all.maxX(), nearX), y = start(all.minY(), all.maxY(), nearY), z = start(all.minZ(), all.maxZ(), nearZ);
            int sx = Math.min(SIZE, all.getXSpan()), sy = Math.min(SIZE, all.getYSpan()), sz = Math.min(SIZE, all.getZSpan()), lamps = 0;
            short[] into = new short[sx * sy * sz];
            for (int i = 0; i < places.size(); i++) {
                int px = places.get(i).getX() - x, py = places.get(i).getY() - y, pz = places.get(i).getZ() - z;
                if ((px | py | pz) < 0 || px >= sx || py >= sy || pz >= sz) continue;
                into[(pz * sy + py) * sx + px] = cells.getShort(i);
                lamps++;
            }
            return lamps == 0 ? null : new Box(x, y, z, sx, sy, sz, into, lamps);
        }
    }

    private abstract static class Carrier {
        @Nullable Box box;
        /** The look at it that is under way. */
        @Nullable CompletableFuture<@Nullable Box> look;
        long lookedAt = NEVER;
        boolean changed;
        double distance;
        boolean seen;

        /** Finds the box round its lamps, null without any. What only this thread may read is read before it returns. */
        abstract CompletableFuture<@Nullable Box> look(ClientLevel level, Vec3 camera);

        boolean isDue() {
            long since = ticks - lookedAt;
            return look == null && since >= CHANGED_LOOK_TICKS && (changed || since >= LOOK_TICKS || since >= LARGE_LOOK_TICKS && isLarge());
        }

        /** Takes the box a finished look has found. The same box as before stays the same object, and is not uploaded again. */
        void take() {
            if (look == null || !look.isDone()) return;
            CompletableFuture<@Nullable Box> done = look;
            look = null;
            if (done.isCompletedExceptionally()) {
                // a block changed under the look: the box stays as it is until the next one
                if (!warned) done.whenComplete((none, e) -> LOGGER.warn("Bloom: the lamps on a ship could not be read, and stay as they were", e));
                warned = true;
                return;
            }
            Box found = done.join();
            if (found == null || !found.sameAs(box)) box = found;
        }

        /** From its block grid to the world, as it is drawn in this frame. */
        abstract @Nullable Matrix4d toWorld(float partialTick);

        abstract boolean isLarge();

        /** Whether its faces are shaded by where they point in the world, and not in its block grid. */
        abstract boolean isShadedByTheWorld();

        /**
         * The number of the portal it is seen through: its lamps are looked up only for the pixels {@link PortalDepth} has
         * under that number, and nothing else is looked up there. 0 for what is seen from anywhere.
         */
        int portal() {
            return 0;
        }
    }

    private static final class Ship extends Carrier {
        ShipRef ship;

        Ship(ShipRef ship) {
            this.ship = ship;
        }

        /** A section of its blocks and the lowest corner of that. */
        private record Part(LevelChunkSection section, int x, int y, int z) {}

        @Override
        CompletableFuture<@Nullable Box> look(ClientLevel level, Vec3 camera) {
            BoundingBox blocks = ship.shipyardBlocks();
            Matrix4d toShip = ship.worldToShip(ShipRef.Pose.RENDER);
            if (blocks == null || toShip == null) return CompletableFuture.completedFuture(null);
            Vector3d at = toShip.transformPosition(new Vector3d(camera.x, camera.y, camera.z));
            int x = start(blocks.minX(), blocks.maxX(), at.x), y = start(blocks.minY(), blocks.maxY(), at.y), z = start(blocks.minZ(), blocks.maxZ(), at.z);
            List<Part> parts = new ArrayList<>();
            for (int cx = x >> 4; cx <= x + SIZE - 1 >> 4; cx++) {
                for (int cz = z >> 4; cz <= z + SIZE - 1 >> 4; cz++) {
                    if (!(level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
                    LevelChunkSection[] column = chunk.getSections();
                    for (int cy = y >> 4; cy <= y + SIZE - 1 >> 4; cy++) {
                        int number = cy - level.getMinSection();
                        LevelChunkSection section = number < 0 || number >= column.length ? null : column[number];
                        if (section != null && !section.hasOnlyAir()) parts.add(new Part(section, cx << 4, cy << 4, cz << 4));
                    }
                }
            }
            return CompletableFuture.supplyAsync(() -> {
                Found found = new Found();
                for (Part part : parts) look(part.section, level, part.x, part.y, part.z, found);
                return found.box(at.x, at.y, at.z);
            }, Util.backgroundExecutor());
        }

        private static void look(LevelChunkSection section, ClientLevel level, int x0, int y0, int z0, Found found) {
            if (!section.maybeHas(state -> LampCells.cellOf(state) != 0)) return;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        short cell = LampCells.cellAt(section.getBlockState(x, y, z), level, x0 + x, y0 + y, z0 + z);
                        // a screen's picture is not followed onto ships
                        if (LampCells.isEmitter(cell)) found.add(new BlockPos(x0 + x, y0 + y, z0 + z), cell);
                    }
                }
            }
        }

        @Override
        @Nullable Matrix4d toWorld(float partialTick) {
            return ship.shipToWorld(ShipRef.Pose.RENDER);
        }

        @Override
        boolean isLarge() {
            BoundingBox blocks = ship.shipyardBlocks();
            return blocks != null && Math.max(blocks.getXSpan(), Math.max(blocks.getYSpan(), blocks.getZSpan())) > SIZE;
        }

        @Override
        boolean isShadedByTheWorld() {
            return false;
        }
    }

    private static final class Contraption extends Carrier {
        final Entity entity;

        Contraption(Entity entity) {
            this.entity = entity;
        }

        @Override
        CompletableFuture<@Nullable Box> look(ClientLevel level, Vec3 camera) {
            Found found = new Found();
            Contraptions.forEachBlock(entity, (pos, state) -> {
                short cell = LampCells.cellOf(state);
                if (LampCells.isEmitter(cell)) found.add(pos.immutable(), cell);
            });
            Matrix4d toWorld = found.places.isEmpty() ? null : toWorld(1f);
            if (toWorld == null || Math.abs(toWorld.determinant()) < 1.0e-9) return CompletableFuture.completedFuture(null);
            Vector3d at = toWorld.invert().transformPosition(new Vector3d(camera.x, camera.y, camera.z));
            return CompletableFuture.completedFuture(found.box(at.x, at.y, at.z));
        }

        @Override
        @Nullable Matrix4d toWorld(float partialTick) {
            Matrix4d toWorld = Contraptions.toWorld(entity, partialTick);
            ShipRef ship = toWorld == null || !Ships.available() ? null : Ships.managing(entity);
            if (ship == null) return toWorld;
            Matrix4d shipToWorld = ship.shipToWorld(ShipRef.Pose.RENDER);
            return shipToWorld == null ? null : new Matrix4d(shipToWorld).mul(toWorld);
        }

        @Override
        boolean isLarge() {
            return false;
        }

        @Override
        boolean isShadedByTheWorld() {
            return true;
        }
    }

    /** The land behind one of Immersive Portals' portals: it is drawn here, and its blocks are in another place or level. */
    private static final class Portal extends Carrier {
        final Entity entity;
        /** The cube of the land behind it that was looked at last, and whether there was one. */
        int x, y, z;
        boolean looked;

        Portal(Entity entity) {
            this.entity = entity;
        }

        @Override
        CompletableFuture<@Nullable Box> look(ClientLevel level, Vec3 camera) {
            Portals.View shown = Portals.view(entity);
            looked = shown != null;
            if (shown == null) return CompletableFuture.completedFuture(null);
            // as much of it as fits, from the portal on in the direction it is looked through
            Vector3d eye = new Matrix4d(shown.toWorld()).invert().transformPosition(new Vector3d(camera.x, camera.y, camera.z));
            Vector3d ahead = new Vector3d(shown.leadsTo().x - eye.x, shown.leadsTo().y - eye.y, shown.leadsTo().z - eye.z);
            if (ahead.lengthSquared() > 1.0e-6) ahead.normalize(SIZE / 2.0 - 4);
            double nearX = shown.leadsTo().x + ahead.x, nearY = shown.leadsTo().y + ahead.y, nearZ = shown.leadsTo().z + ahead.z;
            int x = this.x = Mth.floor(nearX) - SIZE / 2, y = this.y = Mth.floor(nearY) - SIZE / 2, z = this.z = Mth.floor(nearZ) - SIZE / 2;
            ClientLevel behind = shown.level();
            List<Ship.Part> parts = new ArrayList<>();
            for (int cx = x >> 4; cx <= x + SIZE - 1 >> 4; cx++) {
                for (int cz = z >> 4; cz <= z + SIZE - 1 >> 4; cz++) {
                    if (!(behind.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
                    LevelChunkSection[] column = chunk.getSections();
                    for (int cy = y >> 4; cy <= y + SIZE - 1 >> 4; cy++) {
                        int number = cy - behind.getMinSection();
                        LevelChunkSection section = number < 0 || number >= column.length ? null : column[number];
                        if (section != null && !section.hasOnlyAir()) parts.add(new Ship.Part(section, cx << 4, cy << 4, cz << 4));
                    }
                }
            }
            return CompletableFuture.supplyAsync(() -> {
                Found found = new Found();
                for (Ship.Part part : parts) Ship.look(part.section(), behind, part.x(), part.y(), part.z(), found);
                found.keep(x, y, z);
                return found.box(nearX, nearY, nearZ);
            }, Util.backgroundExecutor());
        }

        @Override
        @Nullable Matrix4d toWorld(float partialTick) {
            Portals.View shown = Portals.view(entity);
            return shown == null ? null : shown.toWorld();
        }

        @Override
        boolean isLarge() {
            return true;
        }

        @Override
        boolean isShadedByTheWorld() {
            return false;
        }

        @Override
        int portal() {
            return entity.getId() + 1;
        }

        /** Whether a block is in the land that was looked at; its level is not known here, so one of another may count too. */
        boolean holds(BlockPos pos) {
            int px = pos.getX() - x, py = pos.getY() - y, pz = pos.getZ() - z;
            return looked && (px | py | pz) >= 0 && px < SIZE && py < SIZE && pz < SIZE;
        }
    }

    // everything here is on the client's thread, but for the looks at ships
    private static final Map<Object, Carrier> carriers = new HashMap<>();
    private static List<Carrier> nearest = List.of();
    /** Client ticks, counted here, for the world's time may stand still. */
    private static long ticks, searchedAt = NEVER, pausedUntil;
    private static @Nullable ClientLevel searchedLevel;
    private static boolean warned;

    private static int texture;
    private static ShortBuffer upload;
    private static final Box[] slots = new Box[SLOTS];
    private static long uploads;

    private MovingLamps() {}

    /** Where a box of the size begins that lies between two ends, or round a place between them. */
    private static int start(int min, int max, double near) {
        return max - min < SIZE ? min : Mth.clamp(Mth.floor(near) - SIZE / 2, min, max - SIZE + 1);
    }

    static void forget() {
        carriers.clear();
        nearest = List.of();
        searchedAt = NEVER;
    }

    /** A block changed: a ship that has it, or the land behind a portal, is looked at again within a few ticks. */
    static void blockChanged(BlockPos pos) {
        if (carriers.isEmpty()) return;
        if (Portals.available()) {
            for (Carrier carrier : carriers.values()) if (carrier instanceof Portal portal && portal.holds(pos)) carrier.changed = true;
        }
        if (!Ships.available() || !Ships.inShipyard(searchedLevel, pos)) return;
        ShipRef ship = Ships.managing(searchedLevel, pos);
        Carrier carrier = ship == null ? null : carriers.get(ship.id());
        if (carrier != null) carrier.changed = true;
    }

    /** Once a client tick. */
    static void tick(@Nullable ClientLevel level, boolean on) {
        if (level == null || !on) {
            if (searchedLevel != null) forget();
            searchedLevel = null;
            return;
        }
        if (searchedLevel != level) forget();
        searchedLevel = level;
        if (++ticks < pausedUntil) return;
        try {
            Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            if (ticks - searchedAt >= SEARCH_TICKS) {
                searchedAt = ticks;
                search(level, camera);
            }
            // those that have waited longest come first
            List<Carrier> due = carriers.values().stream().filter(Carrier::isDue).sorted(Comparator.comparingLong(carrier -> carrier.lookedAt)).limit(LOOKS_A_TICK).toList();
            for (Carrier carrier : due) {
                carrier.changed = false;
                carrier.lookedAt = ticks;
                carrier.look = carrier.look(level, camera);
            }
            carriers.values().forEach(Carrier::take);
            nearest = carriers.values().stream().filter(carrier -> carrier.box != null).sorted(Comparator.comparingDouble(carrier -> carrier.distance)).limit(SLOTS).toList();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Bloom: the lamps on ships and contraptions could not be read", e);
            forget();
            pausedUntil = ticks + PAUSE_TICKS;
        }
    }

    private static void search(ClientLevel level, Vec3 camera) {
        for (Carrier carrier : carriers.values()) carrier.seen = false;
        if (Ships.available()) {
            Ships.forEachLoaded(level, ship -> {
                AABB box = ship.worldAabb();
                double distance = box == null ? Double.MAX_VALUE : Math.sqrt(box.distanceToSqr(camera));
                if (distance > REACH) return;
                Carrier carrier = carriers.computeIfAbsent(ship.id(), id -> new Ship(ship));
                ((Ship) carrier).ship = ship;
                carrier.distance = distance;
                carrier.seen = true;
            });
        }
        if (Contraptions.available()) {
            for (Entity entity : level.entitiesForRendering()) {
                if (!Contraptions.is(entity)) continue;
                // one on a ship is kept at the ship's own blocks
                AABB box = entity.getBoundingBox();
                ShipRef ship = Ships.available() ? Ships.managing(entity) : null;
                if (ship != null && ship.worldAabb() != null) box = ship.worldAabb();
                double distance = Math.sqrt(box.distanceToSqr(camera));
                if (distance > REACH) continue;
                Carrier carrier = carriers.computeIfAbsent(entity, key -> new Contraption(entity));
                carrier.distance = distance;
                carrier.seen = true;
            }
        }
        if (Portals.available()) {
            for (Entity entity : level.entitiesForRendering()) {
                if (!Portals.is(entity)) continue;
                double distance = Math.sqrt(entity.getBoundingBox().distanceToSqr(camera));
                if (distance > REACH) continue;
                Carrier carrier = carriers.computeIfAbsent(entity, key -> new Portal(entity));
                carrier.distance = distance;
                carrier.seen = true;
            }
        }
        carriers.values().removeIf(carrier -> !carrier.seen);
    }

    /**
     * Uploads what is new, binds the texture to its unit and writes the boxes out: what takes a place relative to the camera
     * into a box's cells, the ball round it, and its size with the slot it lies in (as many as a box has cells a side more where
     * {@link Carrier#isShadedByTheWorld}), and first of four the {@link Carrier#portal number} of the portal it is seen through.
     * For the render thread, inside the bloom's saved GL state.
     */
    static int bind(int unit, Vec3 camera, float partialTick, float[] matrices, float[] balls, float[] sizes, float[] portals) {
        if (nearest.isEmpty()) return 0;
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
        if (texture == 0) create();
        else GL11C.glBindTexture(GL12C.GL_TEXTURE_3D, texture);
        int count = 0, cells = 0;
        for (Carrier carrier : nearest) {
            Box box = carrier.box;
            Matrix4d toWorld = box == null ? null : carrier.toWorld(partialTick);
            if (toWorld == null || Math.abs(toWorld.determinant()) < 1.0e-9) continue;
            int slot = slotOf(box);
            if (slot < 0) {
                // what doesn't fit into this frame comes with the next
                if (cells > 0 && cells + box.cells.length > MOST_CELLS_A_FRAME) continue;
                slot = freeSlot();
                if (slot < 0) continue;
                cells += box.cells.length;
                upload(box, slot);
            }
            Vector3d middle = toWorld.transformPosition(new Vector3d(box.x + box.sx / 2.0, box.y + box.sy / 2.0, box.z + box.sz / 2.0));
            Vector3d corner = toWorld.transformPosition(new Vector3d(box.x, box.y, box.z));
            balls[count * 4] = (float) (middle.x - camera.x);
            balls[count * 4 + 1] = (float) (middle.y - camera.y);
            balls[count * 4 + 2] = (float) (middle.z - camera.z);
            balls[count * 4 + 3] = (float) (middle.distance(corner) + 0.1);
            sizes[count * 4] = box.sx;
            sizes[count * 4 + 1] = box.sy;
            sizes[count * 4 + 2] = box.sz;
            sizes[count * 4 + 3] = slot + (carrier.isShadedByTheWorld() ? SIZE : 0);
            portals[count * 4] = carrier.portal();
            Matrix4d into = toWorld.invert().translate(camera.x, camera.y, camera.z).translateLocal(-box.x, -box.y, -box.z);
            for (int column = 0; column < 4; column++) {
                for (int row = 0; row < 4; row++) matrices[count * 16 + column * 4 + row] = (float) into.get(column, row);
            }
            count++;
        }
        return count;
    }

    private static int slotOf(Box box) {
        for (int i = 0; i < SLOTS; i++) if (slots[i] == box) return i;
        return -1;
    }

    /** A slot none of the nearest carriers' boxes lies in. */
    private static int freeSlot() {
        search:
        for (int i = 0; i < SLOTS; i++) {
            if (slots[i] != null) {
                for (Carrier carrier : nearest) if (carrier.box == slots[i]) continue search;
            }
            return i;
        }
        return -1;
    }

    private static void upload(Box box, int slot) {
        PixelUnpacking.plain();
        upload.clear();
        upload.put(box.cells).flip();
        GL12C.glTexSubImage3D(GL12C.GL_TEXTURE_3D, 0, 0, 0, slot * SIZE, box.sx, box.sy, box.sz, GL11C.GL_RGBA, GL12C.GL_UNSIGNED_SHORT_4_4_4_4, upload);
        slots[slot] = box;
        uploads++;
    }

    private static void create() {
        texture = GL11C.glGenTextures();
        upload = MemoryUtil.memAllocShort(SIZE * SIZE * SIZE);
        GL11C.glBindTexture(GL12C.GL_TEXTURE_3D, texture);
        GL11C.glTexParameteri(GL12C.GL_TEXTURE_3D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL12C.GL_TEXTURE_3D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL12C.GL_TEXTURE_3D, GL12C.GL_TEXTURE_MAX_LEVEL, 0);
        PixelUnpacking.plain();
        GL12C.glTexImage3D(GL12C.GL_TEXTURE_3D, 0, GL11C.GL_RGBA4, SIZE, SIZE, SIZE * SLOTS, 0, GL11C.GL_RGBA, GL12C.GL_UNSIGNED_SHORT_4_4_4_4, (ByteBuffer) null);
    }

    /** Gives the texture back, once the bloom is off. Render thread. */
    static void free() {
        if (texture == 0) return;
        GL11C.glDeleteTextures(texture);
        MemoryUtil.memFree(upload);
        texture = 0;
        upload = null;
        Arrays.fill(slots, null);
    }

    /**
     * The number the land behind portals is kept under while it is drawn: that of the nearest of them that has lamps behind
     * it. 0 when none has, and nothing needs keeping.
     */
    static int portalOf(List<? extends Entity> portals) {
        if (portals.isEmpty()) return 0;
        for (Carrier carrier : nearest) if (carrier instanceof Portal portal && portals.contains(portal.entity)) return carrier.portal();
        return 0;
    }

    static int lamps() {
        int lamps = 0;
        for (Carrier carrier : nearest) if (carrier.box != null) lamps += carrier.box.lamps;
        return lamps;
    }

    /** For tests. */
    static String stats() {
        return lamps() + " lamps on " + nearest.size() + " of " + carriers.size() + " ships and contraptions, " + uploads + " uploads";
    }
}
