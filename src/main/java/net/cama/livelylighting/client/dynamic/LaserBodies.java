package net.cama.livelylighting.client.dynamic;

import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The bodies a laser stops on, along its whole length (0.12.2; before, only within 32 blocks of the eye, because the game's
 * entity search over a long beam's box went through every body in a box up to 1024 blocks on a side).
 *
 * <p>A client knows only the bodies within the server's entity range (a few hundred at most on a busy server), so the whole
 * list is cheap to look through directly: once a tick, the first time a laser asks, every pickable body's box is copied into
 * plain arrays (a body on a Valkyrien Skies ship at its place in the world); each beam then tests those boxes in one tight loop
 * that drops a box whose middle lies further from the beam than its own half diagonal before the exact test. No search of the
 * level's entity sections and nothing allocated per beam. The boxes are the tick's, as the game's own crosshair uses.
 * Switch {@code -Dlivelylighting.laserBodies=near} for the way before (the game's search, 32 blocks).
 */
final class LaserBodies {
    private static double[] box = new double[6 * 256];
    private static int[] ids = new int[256];
    private static int[] roots = new int[256];
    private static int count;
    private static long builtTick = Long.MIN_VALUE;
    private static Level builtLevel;
    /** How long the last builds and tests took, nanoseconds (for tests), and how many boxes the last build kept. */
    static long buildNanos, testNanos, tests;

    /** Whether bodies stop a beam only within 32 blocks, by the game's search (the way before; read at each use, for tests). */
    static boolean nearOnly() {
        return "near".equalsIgnoreCase(System.getProperty("livelylighting.laserBodies"));
    }

    private LaserBodies() {
    }

    /** How many bodies the last build kept (for tests). */
    static int count() {
        return count;
    }

    /** Copies the boxes of every body a beam can stop on, once a tick. */
    private static void build(Level level) {
        long tick = level.getGameTime();
        if (tick == builtTick && level == builtLevel) return;
        long t0 = System.nanoTime();
        builtTick = tick;
        builtLevel = level;
        count = 0;
        if (!(level instanceof ClientLevel client)) return;
        boolean ships = Ships.available();
        for (Entity entity : client.entitiesForRendering()) {
            if (entity.isMultipartEntity()) {
                net.minecraftforge.entity.PartEntity<?>[] parts = entity.getParts();
                if (parts != null) {
                    for (net.minecraftforge.entity.PartEntity<?> part : parts) {
                        if (part.isPickable()) add(part, entity.getId(), entity.getRootVehicle().getId(), ships, level);
                    }
                }
            }
            if (entity.isSpectator() || !entity.isPickable()) continue;
            add(entity, entity.getId(), entity.getRootVehicle().getId(), ships, level);
        }
        buildNanos = System.nanoTime() - t0;
    }

    private static void add(Entity entity, int id, int root, boolean ships, Level level) {
        AABB b = entity.getBoundingBox();
        double pick = entity.getPickRadius();
        if (pick != 0) b = b.inflate(pick);
        if (ships && Ships.inShipyard(level, b.minX, b.minY, b.minZ)) {
            // a body on a ship lives in the shipyard: its box where the ship has it in the world
            ShipRef ship = Ships.managing(entity);
            if (ship == null) return;
            AABB w = Ships.toWorld(level, b);
            if (w == null) return;
            b = w;
        }
        if (count == ids.length) {
            int n = count * 2;
            ids = java.util.Arrays.copyOf(ids, n);
            roots = java.util.Arrays.copyOf(roots, n);
            box = java.util.Arrays.copyOf(box, n * 6);
        }
        int o = count * 6;
        box[o] = b.minX;
        box[o + 1] = b.minY;
        box[o + 2] = b.minZ;
        box[o + 3] = b.maxX;
        box[o + 4] = b.maxY;
        box[o + 5] = b.maxZ;
        ids[count] = id;
        roots[count] = root;
        count++;
    }

    /**
     * The distance from {@code e} along the unit {@code d} at which the first body's box is entered, up to {@code max}; NaN for
     * none. The holder ({@code holderId}) and whatever shares its mount ({@code holderRoot}: the horse it rides, the boat it sits
     * in) never stop it, nor a body the beam starts inside. {@code holderRoot} -1 for none.
     */
    static double hit(Level level, Vec3 e, Vec3 d, double max, int holderId, int holderRoot) {
        build(level);
        long t0 = System.nanoTime();
        double ex = e.x, ey = e.y, ez = e.z, dx = d.x, dy = d.y, dz = d.z;
        double ix = dx == 0 ? Double.POSITIVE_INFINITY : 1.0 / dx;
        double iy = dy == 0 ? Double.POSITIVE_INFINITY : 1.0 / dy;
        double iz = dz == 0 ? Double.POSITIVE_INFINITY : 1.0 / dz;
        double best = max;
        boolean found = false;
        final double[] bx = box;
        for (int i = 0, o = 0; i < count; i++, o += 6) {
            if (ids[i] == holderId || roots[i] == holderRoot) continue;
            double x0 = bx[o], y0 = bx[o + 1], z0 = bx[o + 2], x1 = bx[o + 3], y1 = bx[o + 4], z1 = bx[o + 5];
            // the box's middle against the beam: further off than its half diagonal, or behind or past, and it can't be hit
            double cx = (x0 + x1) * 0.5 - ex, cy = (y0 + y1) * 0.5 - ey, cz = (z0 + z1) * 0.5 - ez;
            double hx = (x1 - x0) * 0.5, hy = (y1 - y0) * 0.5, hz = (z1 - z0) * 0.5;
            double r2 = hx * hx + hy * hy + hz * hz;
            double t = cx * dx + cy * dy + cz * dz;
            double r = Math.sqrt(r2);
            if (t < -r || t > best + r) continue;
            double off2 = cx * cx + cy * cy + cz * cz - t * t;
            if (off2 > r2) continue;
            // the beam starting inside it
            if (ex > x0 && ex < x1 && ey > y0 && ey < y1 && ez > z0 && ez < z1) continue;
            // the exact test: where the beam enters the box
            double ta = (x0 - ex) * ix, tb = (x1 - ex) * ix;
            double tmin = Math.min(ta, tb), tmax = Math.max(ta, tb);
            ta = (y0 - ey) * iy;
            tb = (y1 - ey) * iy;
            tmin = Math.max(tmin, Math.min(ta, tb));
            tmax = Math.min(tmax, Math.max(ta, tb));
            ta = (z0 - ez) * iz;
            tb = (z1 - ez) * iz;
            tmin = Math.max(tmin, Math.min(ta, tb));
            tmax = Math.min(tmax, Math.max(ta, tb));
            if (Double.isNaN(tmin) || tmax < tmin || tmax < 0 || tmin > best) continue;
            best = Math.max(0.0, tmin);
            found = true;
        }
        testNanos += System.nanoTime() - t0;
        tests++;
        return found ? best : Double.NaN;
    }
}
