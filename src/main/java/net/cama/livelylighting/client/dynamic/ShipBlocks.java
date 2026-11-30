package net.cama.livelylighting.client.dynamic;

import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The blocks of Valkyrien Skies ships for Colorful Lighting's block volume (0.6.0): a ship's blocks live in the shipyard,
 * so the volume the dynamic lights are propagated through knew nothing of them, and a lamp on a ship lit the ground through
 * the ship's hull and its glass tinted nothing. Every client tick the loaded ships and their world boxes are noted; when
 * Colorful Lighting rebuilds its volume (on its worker), every block of every ship in the cube is written at the world cells
 * it is drawn in.
 *
 * <p>A block is written at the cells whose centres lie in it (0.6.5), a little widened so a turned wall one block thick has
 * no gaps for light going diagonally: one cell for a ship on the grid, two across for one standing half a block off it.
 * Until then a block of a turned or scaled ship took its centre's cell and the cells of its eight corners: up to eight cells
 * for one block, so a one-block ship with a lamp on each face stood in a dark lump of its own cells that changed with every
 * turn, and its light flickered.
 * A block that gives light itself takes its centre's cell only, where its light starts: written beside that cell it shadowed
 * one side of its own light. {@code -Dlivelylighting.shipBlocksCentreSampled=false} gives the corners back.
 *
 * <p>The volume is rebuilt every ten ticks on its own. When a ship with lamps near the camera has moved a quarter of a block
 * or turned a few degrees since the last build was asked for, the next is asked for at once (0.6.5, Colorful Lighting
 * 2.10.3's {@code externalBlocksMoved}; {@code -Dlivelylighting.shipLampRebuilds=false}): its lamps move every frame, and
 * for half a second they shone from among the cells its blocks had left.
 *
 * <p>A block that tints light (stained glass) is written by the share of each cell it takes up (0.6.7, Colorful Lighting
 * 2.10.5's {@code BlockWriter.cover}; {@code -Dlivelylighting.shipBlockCoverage=false}): written to whole cells, the colour
 * behind a ship's glass moved a block at a time however slowly the ship went. And a ship with such blocks within reach of a
 * dynamic light has the volume rebuilt as it moves, a fiftieth of a block at a time and as often as
 * {@code client.light_path_update_ticks} allows ({@code -Dlivelylighting.shipGlassRebuilds=false}): the colour followed a
 * ship without lamps only every ten ticks. Which ships tint light is learnt from the shares' answers, so without the shares
 * no ship asks. Blocks that stop light stay whole cells: a hull written in shares would let light along itself.
 */
final class ShipBlocks {
    private static final int BLOCK_BUDGET = 400_000;
    private static final boolean CENTRE_SAMPLED = !"false".equalsIgnoreCase(System.getProperty("livelylighting.shipBlocksCentreSampled", "true"));
    private static final boolean LAMP_REBUILDS = !"false".equalsIgnoreCase(System.getProperty("livelylighting.shipLampRebuilds", "true"));
    /** How far past its faces a turned block still takes a cell's centre, in blocks of the world. */
    private static final double WIDEN = 0.08;
    /** A ship with lamps that went this far (blocks), or whose axes changed by this much, has the volume rebuilt. */
    private static final double MOVED = 0.25, TURNED = 0.05;
    /** The ships asked about lie within this many blocks of the camera (the volume is a 96-block cube round it). */
    private static final double NEAR = 56.0;
    private static final int ASK_TICKS = 2;
    private static final boolean COVERAGE = !"false".equalsIgnoreCase(System.getProperty("livelylighting.shipBlockCoverage", "true"));
    private static final boolean GLASS_REBUILDS = !"false".equalsIgnoreCase(System.getProperty("livelylighting.shipGlassRebuilds", "true"));
    /** A ship with blocks that tint light, within reach of a light, that went this far or turned this much has the volume rebuilt. */
    private static final double GLASS_MOVED = 0.02, GLASS_TURNED = 0.004;
    /** A ship whose axes lie this near the world's is written by its blocks' exact overlap with the cells (under two degrees). */
    private static final double ALIGNED = 0.9995;
    /** The share of a cell a turned block takes up is counted over this many points (a Halton set: no two share a coordinate). */
    private static final int POINTS = 32;
    private static final double[] PX = new double[POINTS], PY = new double[POINTS], PZ = new double[POINTS];

    static {
        for (int i = 0; i < POINTS; i++) {
            PX[i] = halton(i + 1, 2);
            PY[i] = halton(i + 1, 3);
            PZ[i] = halton(i + 1, 5);
        }
    }

    private static double halton(int index, int base) {
        double f = 1.0, r = 0.0;
        while (index > 0) {
            f /= base;
            r += f * (index % base);
            index /= base;
        }
        return r;
    }

    private record Snap(ShipRef ship, AABB box, boolean aligned, double scale, @org.jetbrains.annotations.Nullable Rigid rigid) {}

    /**
     * Switch (0.12.1): {@code -Dlivelylighting.shipBlocksRigid=false} writes the blocks of a ship standing along the world's
     * axes as every ship's, at the cells whose centres lie in them (widened). Read every tick, so it can be changed while the
     * game runs.
     */
    private static boolean rigidOn() {
        return !"false".equalsIgnoreCase(System.getProperty("livelylighting.shipBlocksRigid", "true"));
    }

    /**
     * A ship at its own size standing along the world's axes (0.12.1), mapped to the volume's cells as a whole: each world
     * axis takes one of the ship's axes ({@code from}, with {@code sign}), and the ship's block {@code ref} lies in the world
     * cell {@code base}. Every block then takes exactly one cell, as in the shipyard: no gap, nothing doubled.
     *
     * <p>Until then such a ship's blocks were written at the cells whose centres lie in them, a little widened. A ship whose
     * blocks' centres lie on the cells' borders (a ship flown to a node at a player's feet: its middle at a whole height) had
     * every block written two cells thick along each such axis, and its lamp, written at the cell its centre fell into, sat
     * one way or the other of the border by the last digits of its transform. The light's own cell, worked out elsewhere
     * from the same place, fell on the other side now and then: under the doubled deck instead of in its top, so the light
     * went round the deck's edge and the ceiling it lit went to a third for that tick. Under a ship flying a path that came
     * and went from tick to tick, the flicker seen on a moving ship's lamp.
     *
     * <p>The cell {@code base} keeps to the cell it had while the ship stays within a twentieth of a block of it, so the hover
     * of a ship held on a border never moves its cells; {@link #intoCell} puts the lamp's own light in the cell the lamp was
     * written to, so the light starts where its block is.
     */
    record Rigid(int[] from, int[] sign, int[] ref, int[] base) {
        int cell(BlockPos pos, int axis) {
            int a = from[axis];
            int c = a == 0 ? pos.getX() : a == 1 ? pos.getY() : pos.getZ();
            return base[axis] + sign[axis] * (c - ref[a]);
        }
    }

    /** How far a block of a ship mapped as a whole may lie from its cell's place, in blocks: past it, the ship is turned. */
    private static final double RIGID_ENTER = 0.15, RIGID_LEAVE = 0.25;
    /** How far past its cell a ship's reference block may go before its cell changes (blocks). */
    private static final double RIGID_HOLD = 0.05;
    /** The latest map of each ship mapped as a whole, for the lamps' light (read on any thread). */
    private static volatile Map<Long, Rigid> rigids = Collections.emptyMap();

    /**
     * A lamp's light at the tick (0.12.1): within a quarter of a block of the cell the ship's map gives its block, it is put
     * just inside that cell, so the light's way through the blocks starts in the lamp's own cell. Moves it at most a quarter
     * of a block, mostly by a sixty-fourth; {@code w} itself when nothing is to be done.
     */
    static Vec3 intoCell(long shipId, BlockPos lamp, Vec3 w) {
        Map<Long, Rigid> all = rigids;
        if (all.isEmpty()) return w;
        Rigid r = all.get(shipId);
        if (r == null) return w;
        double x = inside(w.x, r.cell(lamp, 0)), y = inside(w.y, r.cell(lamp, 1)), z = inside(w.z, r.cell(lamp, 2));
        return x == w.x && y == w.y && z == w.z ? w : new Vec3(x, y, z);
    }

    private static final double INSIDE = 1.0 / 64.0;

    private static double inside(double v, int cell) {
        if (v >= cell + INSIDE && v <= cell + 1 - INSIDE) return v;
        if (v < cell - 0.25 || v > cell + 1.25) return v;
        return Math.max(cell + INSIDE, Math.min(cell + 1 - INSIDE, v));
    }

    /** For tests: the ships mapped to the volume as a whole now. */
    static int rigidShips() {
        return rigids.size();
    }

    /**
     * The map of a ship as a whole this tick, or null when it is turned or scaled: its axes along the world's within
     * {@link #RIGID_ENTER} of a block over its size ({@link #RIGID_LEAVE} once mapped), its reference block's cell held as
     * {@link #RIGID_HOLD} allows.
     */
    @org.jetbrains.annotations.Nullable
    private static Rigid rigidOf(ShipRef ship, @org.jetbrains.annotations.Nullable Rigid was) {
        if (Math.abs(ship.scale() - 1.0) > 1.0e-3) return null;
        net.minecraft.world.level.levelgen.structure.BoundingBox bounds = ship.shipyardBlocks();
        if (bounds == null) return null;
        int[] ref = {(bounds.minX() + bounds.maxX()) >> 1, (bounds.minY() + bounds.maxY()) >> 1, (bounds.minZ() + bounds.maxZ()) >> 1};
        double extent = 0.5 * Math.max(bounds.getXSpan(), Math.max(bounds.getYSpan(), bounds.getZSpan())) + 0.5;
        Vec3 centre = Vec3.atCenterOf(new BlockPos(ref[0], ref[1], ref[2]));
        Vec3 c0 = ship.toWorld(centre);
        if (c0 == null) return null;
        int[] from = {-1, -1, -1}, sign = new int[3];
        double worst = 0;
        Vec3[] axes = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
        for (int a = 0; a < 3; a++) {
            Vec3 s = ship.dirToWorld(axes[a]);
            if (s == null) return null;
            double[] v = {s.x, s.y, s.z};
            int k = Math.abs(v[0]) >= Math.abs(v[1]) && Math.abs(v[0]) >= Math.abs(v[2]) ? 0 : Math.abs(v[1]) >= Math.abs(v[2]) ? 1 : 2;
            if (from[k] >= 0) return null;
            from[k] = a;
            sign[k] = v[k] < 0 ? -1 : 1;
            // how far the block at the ship's far end lies from where the whole-ship map puts it
            double off = Math.sqrt(Math.max(0.0, 1.0 - v[k] * v[k])) + Math.abs(1.0 - Math.abs(v[k]));
            worst = Math.max(worst, off * extent);
        }
        if (worst > (was != null ? RIGID_LEAVE : RIGID_ENTER)) return null;
        double[] c = {c0.x, c0.y, c0.z};
        int[] base = new int[3];
        for (int w = 0; w < 3; w++) {
            int held = was != null && java.util.Arrays.equals(was.from, from) && java.util.Arrays.equals(was.sign, sign)
                    ? was.base[w] + was.sign[w] * (ref[from[w]] - was.ref[from[w]]) : Integer.MIN_VALUE;
            base[w] = held != Integer.MIN_VALUE && c[w] >= held - RIGID_HOLD && c[w] <= held + 1 + RIGID_HOLD ? held : (int) Math.floor(c[w]);
        }
        return new Rigid(from, sign, ref, base);
    }

    private static volatile List<Snap> snapshot = Collections.emptyList();
    /** The ships the last fill found a block that tints light on (the worker's answer, read on the client tick). */
    private static volatile Set<Long> tinting = Collections.emptySet();
    /** The fewest ticks between two rebuilds asked for a ship's glass ({@code client.light_path_update_ticks}). */
    private static volatile int glassAskTicks = 1;
    /** Each lamp or glass ship's place and axes when a rebuild was last asked for. */
    private static final Map<Long, double[]> asked = new HashMap<>();
    private static long ticks, lastAsk;

    private ShipBlocks() {}

    /** Where a block goes: the world cell, its state and the shipyard position its state is read at. */
    interface Writer {
        void set(int x, int y, int z, BlockState state, BlockPos statePos);

        /** Whether {@link #cover} is there (Colorful Lighting 2.10.5). */
        boolean covers();

        /** A block that takes up a share of a cell (0 to 1); false when the state takes no light away. */
        boolean cover(int x, int y, int z, BlockState state, BlockPos statePos, float share);
    }

    static void forget() {
        asked.clear();
        snapshot = Collections.emptyList();
        tinting = Collections.emptySet();
        rigids = Collections.emptyMap();
    }

    /** How often a moving ship's glass may ask for the volume: the light paths' own update interval. */
    static void pathInterval(int ticks) {
        glassAskTicks = Math.max(1, ticks);
    }

    /** On the client tick: the loaded ships and their world boxes, for the worker that fills the volume. */
    static void snapshot(ClientLevel level, ShipLamps lamps, WorldLamps worldLamps, List<DynamicLight> lights) {
        ticks++;
        if (!Ships.available()) {
            if (!snapshot.isEmpty()) snapshot = Collections.emptyList();
            if (!rigids.isEmpty()) rigids = Collections.emptyMap();
            return;
        }
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        AABB near = new AABB(camera.x - NEAR, camera.y - NEAR, camera.z - NEAR, camera.x + NEAR, camera.y + NEAR, camera.z + NEAR);
        boolean[] moved = {false}, crept = {false};
        Set<Long> glass = GLASS_REBUILDS && !lights.isEmpty() ? tinting : Collections.emptySet();
        Map<Long, double[]> poses = new HashMap<>();
        List<Snap> out = new ArrayList<>();
        boolean rigidOn = rigidOn();
        Map<Long, Rigid> wasRigid = rigids;
        Map<Long, Rigid> nowRigid = new HashMap<>();
        Ships.forEachLoaded(level, ship -> {
            if (!ship.isLoaded()) return;
            AABB box = ship.worldAabb();
            if (box == null) return;
            Vec3 up = ship.dirToWorld(new Vec3(0, 1, 0)), east = ship.dirToWorld(new Vec3(1, 0, 0));
            boolean aligned = up != null && east != null && Math.abs(up.y) > 0.999 && (Math.abs(east.x) > 0.999 || Math.abs(east.z) > 0.999);
            // a ship near the camera standing along the world's axes is mapped to the cells as a whole (0.12.1)
            Rigid rigid = rigidOn && box.intersects(near) ? rigidOf(ship, wasRigid.get(ship.id())) : null;
            if (rigid != null) nowRigid.put(ship.id(), rigid);
            out.add(new Snap(ship, box, aligned, ship.scale(), rigid));
            if (up == null || east == null || !box.intersects(near)) return;
            // a ship lit by a lamp of the world (0.9.0) counts as one with lamps: its hull's shadow in that light moves with it
            boolean lamp = LAMP_REBUILDS && (lamps.hasLamps(ship.id()) || worldLamps.lights(ship.id()));
            boolean tints = glass.contains(ship.id()) && reached(box, lights);
            if (!lamp && !tints) return;
            Vec3 c = box.getCenter();
            double[] pose = {c.x, c.y, c.z, up.x, up.y, up.z, east.x, east.y, east.z};
            poses.put(ship.id(), pose);
            double[] was = asked.get(ship.id());
            if (was == null) {
                if (lamp) moved[0] = true;
                else crept[0] = true;
                return;
            }
            double went = 0, turned = 0;
            for (int i = 0; i < pose.length; i++) {
                double by = Math.abs(pose[i] - was[i]);
                if (i < 3) went = Math.max(went, by);
                else turned = Math.max(turned, by);
            }
            if (lamp && (went > MOVED || turned > TURNED)) moved[0] = true;
            if (tints && (went > GLASS_MOVED || turned > GLASS_TURNED)) crept[0] = true;
        });
        snapshot = out;
        rigids = nowRigid.isEmpty() ? Collections.emptyMap() : nowRigid;
        asked.keySet().retainAll(poses.keySet());
        if (moved[0] && ticks - lastAsk >= ASK_TICKS || crept[0] && ticks - lastAsk >= glassAskTicks) {
            lastAsk = ticks;
            asked.putAll(poses);
            ColorfulBridge.blocksMoved();
        }
    }

    /** Whether any light reaches a ship's box. */
    private static boolean reached(AABB box, List<DynamicLight> lights) {
        for (DynamicLight l : lights) {
            double dx = Math.max(0.0, Math.max(box.minX - l.pos.x, l.pos.x - box.maxX));
            double dy = Math.max(0.0, Math.max(box.minY - l.pos.y, l.pos.y - box.maxY));
            double dz = Math.max(0.0, Math.max(box.minZ - l.pos.z, l.pos.z - box.maxZ));
            double reach = Math.max(16.0, l.range);
            if (dx * dx + dy * dy + dz * dz <= reach * reach) return true;
        }
        return false;
    }

    /** Colorful Lighting's worker: every block of every ship in the cube, at the world cells it is drawn in. */
    static void fill(ClientLevel level, int ox, int oy, int oz, int size, Writer out) {
        List<Snap> ships = snapshot;
        if (ships.isEmpty()) {
            if (!tinting.isEmpty()) tinting = Collections.emptySet();
            return;
        }
        AABB cube = new AABB(ox, oy, oz, ox + size, oy + size, oz + size);
        int[] budget = {BLOCK_BUDGET};
        Set<Long> found = new HashSet<>();
        for (Snap s : ships) {
            if (budget[0] <= 0) break;
            if (!s.box.intersects(cube)) continue;
            if (!CENTRE_SAMPLED) fillCells(s.ship, !s.aligned || Math.abs(s.scale - 1.0) > 0.01, budget, out);
            else if (fillSampled(level, s.ship, s.rigid, budget, out)) found.add(s.ship.id());
        }
        tinting = found;
    }

    /** A block at its centre's cell; with {@code corners} at the cells of its eight corners too (the way before 0.6.5). */
    private static void fillCells(ShipRef ship, boolean corners, int[] budget, Writer out) {
        ship.forEachBlock(state -> !state.isAir(), (pos, state) -> {
            if (budget[0]-- <= 0) return;
            Vec3 centre = Vec3.atCenterOf(pos);
            Vec3 w = ship.toWorld(centre);
            if (w == null) return;
            out.set((int) Math.floor(w.x), (int) Math.floor(w.y), (int) Math.floor(w.z), state, pos);
            if (!corners) return;
            for (int c = 0; c < 8; c++) {
                Vec3 corner = ship.toWorld(centre.add((c & 1) == 0 ? -0.45 : 0.45, (c & 2) == 0 ? -0.45 : 0.45, (c & 4) == 0 ? -0.45 : 0.45));
                if (corner != null) out.set((int) Math.floor(corner.x), (int) Math.floor(corner.y), (int) Math.floor(corner.z), state, pos);
            }
        });
    }

    /**
     * Each block at the cells whose centres lie in it; a block that tints light at every cell it reaches into, by the share of
     * the cell it takes up (the exact overlap for a ship along the world's axes, counted over {@link #POINTS} points in the
     * cell for a turned one). The ship's axes in the world are taken once from its first block (the map is linear), so a block
     * costs no transform of its own. True when the ship has a block that tints light.
     */
    private static boolean fillSampled(ClientLevel level, ShipRef ship, @org.jetbrains.annotations.Nullable Rigid rigid, int[] budget, Writer out) {
        // 0..2 the first block's centre in the world, 3..11 the world's step per block along the ship's x, y and z,
        // 12..14 one over each step's length squared, 15..17 how far a cell's centre may lie from the block's along each
        // of the ship's axes, in blocks of the ship, 18..20 the reach of a block along the world's axes,
        // 21..23 half the block itself along the world's axes (its own size for a ship along them, its box for a turned one)
        final double[] m = new double[24];
        final int[] first = new int[3];
        final boolean[] have = {false}, failed = {false}, aligned = {true}, tints = {false};
        final boolean shares = COVERAGE && out.covers();
        ship.forEachBlock(state -> !state.isAir(), (pos, state) -> {
            if (failed[0] || budget[0]-- <= 0) return;
            if (!have[0]) {
                Vec3 ref = Vec3.atCenterOf(pos);
                Vec3 w0 = ship.toWorld(ref), wx = ship.toWorld(ref.add(1, 0, 0)), wy = ship.toWorld(ref.add(0, 1, 0)), wz = ship.toWorld(ref.add(0, 0, 1));
                if (w0 == null || wx == null || wy == null || wz == null) {
                    failed[0] = true;
                    return;
                }
                m[0] = w0.x;
                m[1] = w0.y;
                m[2] = w0.z;
                Vec3[] steps = {wx.subtract(w0), wy.subtract(w0), wz.subtract(w0)};
                for (int a = 0; a < 3; a++) {
                    m[3 + a * 3] = steps[a].x;
                    m[4 + a * 3] = steps[a].y;
                    m[5 + a * 3] = steps[a].z;
                    double len2 = Math.max(1.0e-9, steps[a].lengthSqr()), len = Math.sqrt(len2);
                    m[12 + a] = 1.0 / len2;
                    // half the block, and never less than half a cell of the world, a little widened
                    m[15 + a] = (Math.max(0.5 * len, 0.5) + WIDEN) / len;
                }
                for (int a = 0; a < 3; a++) {
                    m[18 + a] = Math.abs(m[3 + a]) * m[15] + Math.abs(m[6 + a]) * m[16] + Math.abs(m[9 + a]) * m[17];
                    m[21 + a] = 0.5 * (Math.abs(m[3 + a]) + Math.abs(m[6 + a]) + Math.abs(m[9 + a]));
                }
                double[] own = new double[3];
                for (int a = 0; a < 3; a++) {
                    double len = steps[a].length();
                    double ax = Math.abs(steps[a].x), ay = Math.abs(steps[a].y), az = Math.abs(steps[a].z);
                    int k = ax >= ay && ax >= az ? 0 : ay >= az ? 1 : 2;
                    if (Math.max(ax, Math.max(ay, az)) < ALIGNED * len || own[k] != 0.0) aligned[0] = false;
                    own[k] = 0.5 * len;
                }
                if (aligned[0]) System.arraycopy(own, 0, m, 21, 3);
                first[0] = pos.getX();
                first[1] = pos.getY();
                first[2] = pos.getZ();
                have[0] = true;
            }
            int bx = pos.getX() - first[0], by = pos.getY() - first[1], bz = pos.getZ() - first[2];
            double wx = m[0] + bx * m[3] + by * m[6] + bz * m[9];
            double wy = m[1] + bx * m[4] + by * m[7] + bz * m[10];
            double wz = m[2] + bx * m[5] + by * m[8] + bz * m[11];
            // a ship standing along the world's axes (0.12.1): a lamp and a block that stops light take the one cell the
            // ship's map gives them; glass below still goes by the share of each cell it takes up
            if (rigid != null && (state.getLightEmission() > 0 || !shares || state.isSolidRender(level, pos))) {
                out.set(rigid.cell(pos, 0), rigid.cell(pos, 1), rigid.cell(pos, 2), state, pos);
                return;
            }
            if (state.getLightEmission() > 0) {
                // a lamp: where its light starts, and nowhere beside it
                out.set((int) Math.floor(wx), (int) Math.floor(wy), (int) Math.floor(wz), state, pos);
                return;
            }
            if (shares && !state.isSolidRender(level, pos)) {
                // a block that may tint light: the share of every cell it reaches into
                double lx = wx - m[21], ux = wx + m[21], ly = wy - m[22], uy = wy + m[22], lz = wz - m[23], uz = wz + m[23];
                int x0 = (int) Math.floor(lx), x1 = (int) Math.ceil(ux) - 1;
                int y0 = (int) Math.floor(ly), y1 = (int) Math.ceil(uy) - 1;
                int z0 = (int) Math.floor(lz), z1 = (int) Math.ceil(uz) - 1;
                if (!aligned[0]) budget[0] -= 8;
                for (int cz = z0; cz <= z1; cz++) {
                    for (int cy = y0; cy <= y1; cy++) {
                        for (int cx = x0; cx <= x1; cx++) {
                            float share;
                            if (aligned[0]) {
                                double sx = Math.min(cx + 1, ux) - Math.max(cx, lx), sy = Math.min(cy + 1, uy) - Math.max(cy, ly), sz = Math.min(cz + 1, uz) - Math.max(cz, lz);
                                if (sx <= 0 || sy <= 0 || sz <= 0) continue;
                                share = (float) (sx * sy * sz);
                            } else {
                                int in = 0;
                                for (int p = 0; p < POINTS; p++) {
                                    double qx = cx + PX[p] - wx, qy = cy + PY[p] - wy, qz = cz + PZ[p] - wz;
                                    if (Math.abs(qx * m[3] + qy * m[4] + qz * m[5]) * m[12] > 0.5) continue;
                                    if (Math.abs(qx * m[6] + qy * m[7] + qz * m[8]) * m[13] > 0.5) continue;
                                    if (Math.abs(qx * m[9] + qy * m[10] + qz * m[11]) * m[14] > 0.5) continue;
                                    in++;
                                }
                                share = in / (float) POINTS;
                            }
                            if (share < 0.004f) continue;
                            // a clear state takes nothing: none of its cells need asking
                            if (!out.cover(cx, cy, cz, state, pos, share)) return;
                            tints[0] = true;
                        }
                    }
                }
                return;
            }
            int x0 = (int) Math.ceil(wx - m[18] - 0.5), x1 = (int) Math.floor(wx + m[18] - 0.5);
            int y0 = (int) Math.ceil(wy - m[19] - 0.5), y1 = (int) Math.floor(wy + m[19] - 0.5);
            int z0 = (int) Math.ceil(wz - m[20] - 0.5), z1 = (int) Math.floor(wz + m[20] - 0.5);
            for (int cz = z0; cz <= z1; cz++) {
                double qz = cz + 0.5 - wz;
                for (int cy = y0; cy <= y1; cy++) {
                    double qy = cy + 0.5 - wy;
                    for (int cx = x0; cx <= x1; cx++) {
                        double qx = cx + 0.5 - wx;
                        if (Math.abs(qx * m[3] + qy * m[4] + qz * m[5]) * m[12] > m[15]) continue;
                        if (Math.abs(qx * m[6] + qy * m[7] + qz * m[8]) * m[13] > m[16]) continue;
                        if (Math.abs(qx * m[9] + qy * m[10] + qz * m[11]) * m[14] > m[17]) continue;
                        out.set(cx, cy, cz, state, pos);
                    }
                }
            }
        });
        return tints[0];
    }
}
