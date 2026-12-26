package net.cama.livelylighting.client.dynamic;

import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.source.LaserDefs;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * What a laser does past the first thing that bends it (0.14.0, {@code client.laser_optics}):
 * <ul>
 *   <li>water refracts it, going in and coming out, and throws a part of it back: a little from above, all of it from below at
 *   a shallow angle;</li>
 *   <li>a mirror reflects it;</li>
 *   <li>a crystal splits it into the colours it is made of: a white beam comes out a rainbow, a red one red.</li>
 * </ul>
 * Which blocks are mirrors and crystals is {@link LaserDefs}' list.
 * The first piece of the beam stays {@link Laser}'s own. The pieces after it are looked for here, block by block over the chunk
 * sections the client holds: the game's own ray is too slow to ask once a frame for each of them (Valkyrien Skies looks for
 * ships in every one), so ships are asked for only where one is near. A beam lights one place however often it bends: where its
 * strongest part ends. The graphics card draws the pieces in the same batch as the beam itself. Render thread only.
 */
final class LaserPath {
    /** One straight piece after a bend: {@code at} is how far the light has come to its start. */
    record Leg(Vec3 from, Vec3 dir, double at, double length, boolean landed, boolean bends, List<Stage> stages, float r, float g, float b, float share) {
        Vec3 end() {
            return from.add(dir.scale(length));
        }

        Stage last() {
            return stages.isEmpty() ? new Stage(0.0, r, g, b, share) : stages.get(stages.size() - 1);
        }
    }

    /** The beam's colour and strength past the glass it meets {@code t} blocks along a piece. */
    record Stage(double t, float r, float g, float b, float share) {
    }

    /** The first thing on a line: a block's face, or water's surface ({@code pos} null; {@code intoWater}: going in). */
    record Hit(double t, Direction face, @Nullable ShipRef ship, @Nullable BlockPos pos, BlockState state, boolean intoWater) {
        boolean water() {
            return pos == null;
        }

        boolean bends() {
            return water() || LaserDefs.of(state) != null;
        }

        /** The face's outward direction in the world, against the beam. */
        Vec3 normal(Vec3 dir) {
            Vec3 n = ship == null ? null : ship.faceNormal(face);
            if (n == null) n = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
            return n.dot(dir) > 0 ? n.scale(-1.0) : n;
        }
    }

    /** {@code inside}: the crystal it comes out of, which is no longer in its way. */
    private record Ray(Vec3 from, Vec3 dir, @Nullable BlockPos inside, double at, int bends, boolean wet, boolean split, boolean main, float[] light) {
    }

    private static final int MAX_LEGS = 24;
    private static final int MAX_BENDS = 8;
    /** Weaker than this a part of the beam is dropped. */
    private static final float MIN_SHARE = 0.03f;
    private static final double WATER_INDEX = 1.333;
    /** How strong each colour of a split beam is beside one that came out whole: brighter than its part, so that it still shows. */
    private static final float BAND_SHARE = 0.55f;

    /** The colours a crystal splits white light into, from one side of the fan to the other. */
    private static final float[][] BANDS = {{1f, 0f, 0f}, {1f, 0.5f, 0f}, {1f, 1f, 0f}, {0f, 1f, 0f}, {0f, 1f, 1f}, {0.1f, 0.25f, 1f}, {0.6f, 0f, 1f}};
    /** How much of a band's light the beam must hold to show it. */
    private static final float BAND_MIN = 0.4f;
    /**
     * How far a crystal bends a beam away from the block it grows on, and how far to either side of that its colours spread,
     * radians. Across the bend and not along it: a fan in the plane of the beam is a single line to whoever holds the laser.
     */
    private static final double BEND = Math.toRadians(16), SPREAD = Math.toRadians(13);

    final List<Leg> legs = new ArrayList<>();
    /** The piece the beam's strongest part ends with, and the colour of its light there. */
    @Nullable
    private Leg end;
    private float[] landing = {1f, 1f, 1f, 1f};

    private LaserPath() {
    }

    static boolean enabled() {
        return LivelyConfig.get().client.laser_optics && !"false".equalsIgnoreCase(System.getProperty("livelylighting.laserOptics"));
    }

    static boolean inWater(Level level, Vec3 at) {
        BlockPos pos = BlockPos.containing(at);
        FluidState fluid = level.getFluidState(pos);
        return fluid.is(FluidTags.WATER) && at.y < pos.getY() + fluid.getHeight(level, pos);
    }

    /** Where the beam's first piece meets water or a crystal within {@code reach}; null for nowhere. */
    @Nullable
    static Hit first(Level level, Vec3 from, Vec3 dir, double reach) {
        return new Scan(level, from, dir, null, 1.0, null, inWater(level, from), true, false).run(reach);
    }

    /** The mirror or crystal the beam's first piece ended on; null for a block that only stops it. */
    @Nullable
    static Hit on(Level level, BlockHitResult block, Vec3 from) {
        BlockState state = level.getBlockState(block.getBlockPos());
        if (LaserDefs.of(state) == null) return null;
        ShipRef ship = Ships.available() ? Ships.managing(level, block.getBlockPos()) : null;
        return new Hit(block.getLocation().distanceTo(from), block.getDirection(), ship, block.getBlockPos(), state, false);
    }

    /** Follows the beam from the first bend on. {@code light} is its colour (0 to 1) and strength there. */
    static LaserPath follow(Level level, Hit first, Vec3 at, Vec3 dir, double travelled, double range, float[] light, boolean ultraviolet) {
        LaserPath path = new LaserPath();
        path.landing = light;
        ArrayDeque<Ray> rays = new ArrayDeque<>();
        path.bend(rays, first, at, new Ray(at, dir, null, travelled, 0, first.water() && !first.intoWater, false, true, light), travelled, light, ultraviolet);
        while (!rays.isEmpty() && path.legs.size() < MAX_LEGS) path.follow(level, rays, rays.poll(), range, ultraviolet);
        return path;
    }

    private void follow(Level level, ArrayDeque<Ray> rays, Ray ray, double range, boolean ultraviolet) {
        double reach = Laser.loadedReach(level, ray.from, ray.dir, range - ray.at);
        if (reach < 0.05) return;
        Scan scan = new Scan(level, ray.from, ray.dir, null, 1.0, ray.inside, ray.wet, true, true);
        Hit hit = scan.run(reach);
        if (Ships.available()) hit = ships(level, ray, hit == null ? reach : hit.t, hit, scan);
        double length = hit == null ? reach : hit.t;
        double body = LaserBodies.hit(level, ray.from, ray.dir, length, Integer.MIN_VALUE, Integer.MIN_VALUE);
        boolean landed = hit != null;
        if (!Double.isNaN(body)) {
            length = body;
            landed = true;
            hit = null;
        }
        float[] light = ray.light.clone();
        List<Stage> stages = scan.stages(length, light, ultraviolet);
        boolean bends = hit != null && hit.bends() && ray.bends < MAX_BENDS;
        Leg leg = new Leg(ray.from, ray.dir, ray.at, length, landed, bends, stages, ray.light[0], ray.light[1], ray.light[2], ray.light[3]);
        legs.add(leg);
        if (ray.main) {
            end = leg;
            if (!ray.split) landing = light;
        }
        if (bends) {
            if (ray.main && !ray.split) landing = light;
            bend(rays, hit, leg.end(), ray, ray.at + length, light, ultraviolet);
        }
    }

    /** The nearer of {@code hit} and what the beam meets on a ship, whose glass is added to {@code scan}'s. */
    @Nullable
    private static Hit ships(Level level, Ray ray, double reach, @Nullable Hit hit, Scan scan) {
        Vec3 to = ray.from.add(ray.dir.scale(reach));
        for (ShipRef ship : Ships.intersecting(level, new AABB(ray.from, to).inflate(0.5))) {
            Vec3 a = ship.toShip(ray.from), b = ship.toShip(to);
            if (a == null || b == null) continue;
            double length = a.distanceTo(b);
            if (length < 1.0e-6) continue;
            double scale = reach / length;
            Scan own = new Scan(level, a, b.subtract(a).scale(1.0 / length), ship, scale, ray.inside, false, false, true);
            Hit on = own.run(length);
            scan.glass.addAll(own.glass);
            if (on != null && (hit == null || on.t < hit.t)) hit = on;
        }
        return hit;
    }

    /** Adds what becomes of a beam at a bend. */
    private void bend(ArrayDeque<Ray> rays, Hit hit, Vec3 at, Ray in, double travelled, float[] light, boolean ultraviolet) {
        Vec3 d = in.dir, n = hit.normal(d);
        double cos = Math.min(1.0, -d.dot(n));
        Vec3 back = d.add(n.scale(2.0 * cos)).normalize();
        int bends = in.bends + 1;
        LaserDefs.Optic optic = hit.water() ? null : LaserDefs.of(hit.state);
        if (hit.water()) {
            double eta = hit.intoWater ? 1.0 / WATER_INDEX : WATER_INDEX;
            double sin2 = eta * eta * (1.0 - cos * cos);
            double cosT = Math.sqrt(Math.max(0.0, 1.0 - sin2));
            float reflected = sin2 >= 1.0 ? 1f : (float) fresnel(cos, cosT, eta);
            if (reflected < 1f) {
                Vec3 through = d.scale(eta).add(n.scale(eta * cos - cosT)).normalize();
                add(rays, at.add(n.scale(-1.0e-3)), through, null, travelled, bends, hit.intoWater, in.split, in.main && reflected < 0.5f, light, 1f - reflected);
            }
            add(rays, at.add(n.scale(1.0e-3)), back, null, travelled, bends, !hit.intoWater, in.split, in.main && reflected >= 0.5f, light, reflected);
        } else if (optic != null) {
            if (optic.tints()) {
                light = light.clone();
                LaserFilters.pass(light, new LaserFilters.Filter(optic.r(), optic.g(), optic.b(), 1f, true), ultraviolet);
            }
            if (optic.crystal()) split(rays, hit, at.add(d.scale(0.25)), in, travelled, bends, light, optic.strength(), ultraviolet);
            else add(rays, at.add(n.scale(1.0e-3)), back, null, travelled, bends, in.wet, in.split, in.main, light, optic.strength());
        }
    }

    /** The share of light a surface throws back: {@code cos} the way in, {@code cosT} the way through, for light of no one plane. */
    private static double fresnel(double cos, double cosT, double eta) {
        double s = (eta * cos - cosT) / (eta * cos + cosT), p = (eta * cosT - cos) / (eta * cosT + cos);
        return (s * s + p * p) / 2.0;
    }

    private void split(ArrayDeque<Ray> rays, Hit hit, Vec3 at, Ray in, double travelled, int bends, float[] light, float strength, boolean ultraviolet) {
        Vec3 d = in.dir;
        if (in.main && !in.split) landing = light;
        // the beam bends towards the crystal's tip
        Vec3 axis = new Vec3(0, 1, 0);
        if (hit.state.hasProperty(BlockStateProperties.FACING)) {
            Direction facing = hit.state.getValue(BlockStateProperties.FACING);
            Vec3 turned = hit.ship == null ? null : hit.ship.faceNormal(facing);
            axis = turned != null ? turned : new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        }
        Vec3 out = axis.subtract(d.scale(axis.dot(d)));
        if (out.lengthSqr() < 1.0e-4) out = Math.abs(d.y) < 0.9 ? new Vec3(-d.x * d.y, 1.0 - d.y * d.y, -d.z * d.y) : new Vec3(1.0 - d.x * d.x, -d.y * d.x, -d.z * d.x);
        out = out.normalize();
        Vec3 middle = turned(d, out, BEND), side = d.cross(out);
        if (ultraviolet || in.split) {
            add(rays, at, ultraviolet ? turned(middle, side, SPREAD) : middle, hit.pos, travelled, bends, in.wet, in.split, in.main, light, strength);
            return;
        }
        float[] weights = new float[BANDS.length];
        int shown = 0;
        for (int i = 0; i < BANDS.length; i++) {
            float w = 1f;
            for (int c = 0; c < 3; c++) if (BANDS[i][c] > 0f) w = Math.min(w, light[c] / BANDS[i][c]);
            weights[i] = w >= BAND_MIN ? w : 0f;
            if (weights[i] > 0f) shown++;
        }
        int half = shown / 2;
        for (int i = 0, k = 0; i < BANDS.length; i++) {
            if (weights[i] <= 0f) continue;
            double angle = SPREAD * (2.0 * i / (BANDS.length - 1) - 1.0);
            float[] band = {BANDS[i][0], BANDS[i][1], BANDS[i][2], light[3]};
            add(rays, at, turned(middle, side, angle), hit.pos, travelled, bends, in.wet, true, in.main && k == half, band, weights[i] * strength * (shown == 1 ? 1f : BAND_SHARE));
            k++;
        }
    }

    /** {@code d} turned by an angle towards {@code out}, both of length 1 and square to each other. */
    private static Vec3 turned(Vec3 d, Vec3 out, double angle) {
        return d.scale(Math.cos(angle)).add(out.scale(Math.sin(angle)));
    }

    private static void add(ArrayDeque<Ray> rays, Vec3 from, Vec3 dir, @Nullable BlockPos inside, double at, int bends, boolean wet, boolean split, boolean main,
                            float[] light, float keep) {
        float share = light[3] * keep;
        if (share < MIN_SHARE && !main) return;
        rays.add(new Ray(from, dir, inside, at, bends, wet, split, main, new float[]{light[0], light[1], light[2], share}));
    }

    /** Where the light of the beam's end sits, a little short of what it landed on; null when nothing went on past the bend. */
    @Nullable
    Vec3 spot() {
        if (end == null) return null;
        return end.landed ? end.from.add(end.dir.scale(end.length - Math.min(0.3, end.length * 0.5))) : end.end();
    }

    /** The colour (0 to 1) and strength of the light there: a split beam's lights its middle in the colour it had before. */
    float[] landing() {
        return landing;
    }

    // ---- looking along a line --------------------------------------------------------------------------------------------

    /** Looks along one line through the blocks of the world, or of a ship in the ship's own places. */
    private static final class Scan {
        private record Glass(double t, LaserFilters.Filter filter) {
        }

        /**
         * How far before a block's cell the look at the block starts. The game's own look at a shape first goes a thousandth of its
         * way: from nearer than that it starts inside the shape and answers with the side the line is most against, not the one hit.
         */
        private static final double BEFORE = 4.0e-3;

        final List<Glass> glass = new ArrayList<>(2);
        private final Level level;
        private final Vec3 o, d;
        @Nullable
        private final ShipRef ship;
        /** World blocks per block of the line (a ship's own size). */
        private final double scale;
        /** The block the line starts in, which it passes. */
        @Nullable
        private final BlockPos inside;
        /** Whether it looks for water's surface, and for blocks (without: only for crystals). */
        private final boolean water, blocks;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        private boolean wet;
        private double end;
        @Nullable
        private Hit hit;

        Scan(Level level, Vec3 o, Vec3 d, @Nullable ShipRef ship, double scale, @Nullable BlockPos inside, boolean wet, boolean water, boolean blocks) {
            this.level = level;
            this.o = o;
            this.d = d;
            this.ship = ship;
            this.scale = scale;
            this.inside = inside;
            this.wet = wet;
            this.water = water;
            this.blocks = blocks;
        }

        @Nullable
        Hit run(double to) {
            end = to;
            Laser.walk(o.x, o.y, o.z, d.x, d.y, d.z, 0.0, to, 4, this::section);
            return hit;
        }

        private boolean section(int sx, int sy, int sz, double in, double out) {
            int index = level.getSectionIndexFromSectionY(sy);
            ChunkAccess chunk = index < 0 || index >= level.getSectionsCount() ? null : level.getChunkSource().getChunk(sx, sz, ChunkStatus.FULL, false);
            LevelChunkSection section = chunk == null ? null : chunk.getSection(index);
            if (section == null || section.hasOnlyAir() || !blocks && !section.maybeHas(Scan::stopsFirst)) return !water || surface(false, in);
            Laser.walkBlocks(sx, sy, sz, o.x, o.y, o.z, d.x, d.y, d.z, in, out, (x, y, z, cin, cout) -> cell(section.getBlockState(x & 15, y & 15, z & 15), x, y, z, cin, cout));
            return hit == null;
        }

        private static boolean isWater(BlockState state) {
            return state.getFluidState().is(FluidTags.WATER);
        }

        /** What the look along a beam's first piece is for. */
        private static boolean stopsFirst(BlockState state) {
            return isWater(state) || LaserDefs.isCrystal(state);
        }

        private boolean cell(BlockState state, int x, int y, int z, double in, double out) {
            if (state.isAir()) return !water || surface(false, in);
            pos.set(x, y, z);
            if (pos.equals(inside)) return true;
            boolean crystal = LaserDefs.isCrystal(state);
            Vec3 a = null, b = null;
            BlockHitResult face = null;
            if (blocks || crystal) {
                a = o.add(d.scale(Math.max(0.0, in - BEFORE)));
                b = o.add(d.scale(out + 1.0e-4));
                face = crystal ? drawn(state).clip(a, b, pos) : state.getVisualShape(level, pos, CollisionContext.empty()).clip(a, b, pos);
            }
            double at = face == null ? Double.POSITIVE_INFINITY : along(face);
            // a solid block at the water's edge is what the beam meets there, not the water's end
            if (water && at > in + 1.0e-3) {
                double top = isWater(state) ? y + state.getFluidState().getHeight(level, pos) : Double.NEGATIVE_INFINITY;
                if (!surface(o.y + d.y * (in + 1.0e-5) < top, in)) return false;
                double t = top > y && Math.abs(d.y) > 1.0e-9 ? (top - o.y) / d.y : Double.NaN;
                if (t > in + 1.0e-5 && t < out) hit = new Hit(t, d.y < 0 ? Direction.UP : Direction.DOWN, null, null, state, d.y < 0);
            }
            if (blocks) {
                LaserFilters.Filter filter = LaserFilters.of(state);
                if (!LaserFilters.none(filter)) {
                    BlockHitResult through = state.getShape(level, pos).clip(a, b, pos);
                    if (through != null) glass.add(new Glass(along(through) * scale, filter));
                }
            }
            if (face != null && (hit == null || at < hit.t)) hit = new Hit(at * scale, face.getDirection(), ship, pos.immutable(), state, false);
            return hit == null;
        }

        /** A crystal as it is drawn: twice as tall on its base as the shape the game clicks it by. */
        private VoxelShape drawn(BlockState state) {
            VoxelShape shape = state.getShape(level, pos);
            if (shape.isEmpty() || !state.hasProperty(BlockStateProperties.FACING)) return shape;
            Direction up = state.getValue(BlockStateProperties.FACING);
            double tall = shape.max(up.getAxis()) - shape.min(up.getAxis()), more = Math.min(1.0, 2.0 * tall) - tall;
            return more <= 0.0 ? shape : Shapes.create(shape.bounds().expandTowards(up.getStepX() * more, up.getStepY() * more, up.getStepZ() * more));
        }

        private double along(BlockHitResult on) {
            return Math.max(0.0, on.getLocation().subtract(o).dot(d));
        }

        /** Water beginning or ending at the edge of a cell or section, {@code in} blocks along; false when that ends the look. */
        private boolean surface(boolean now, double in) {
            if (now == wet) return true;
            wet = now;
            // where the line starts, a hair to either side of the surface it was just bent at
            if (in <= 1.0e-4) return true;
            // the first piece ends on the block found for it before
            if (!blocks && in >= end - 1.0e-3) return true;
            hit = new Hit(in, entered(in), null, null, net.minecraft.world.level.block.Blocks.WATER.defaultBlockState(), now);
            return false;
        }

        /** The face the line comes in through {@code t} blocks along: the axis it is nearest a whole block on. */
        private Direction entered(double t) {
            double best = Double.MAX_VALUE;
            Direction.Axis axis = Direction.Axis.Y;
            for (Direction.Axis a : Direction.Axis.values()) {
                double along = d.get(a);
                if (Math.abs(along) < 1.0e-9) continue;
                double p = o.get(a) + along * t, off = Math.abs(p - Math.rint(p));
                if (off < best) {
                    best = off;
                    axis = a;
                }
            }
            return Direction.fromAxisAndDirection(axis, d.get(axis) < 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
        }

        /** What the glass before {@code length} makes of {@code light}, which is left as it comes out. */
        List<Stage> stages(double length, float[] light, boolean ultraviolet) {
            if (glass.isEmpty()) return List.of();
            glass.sort(java.util.Comparator.comparingDouble(Glass::t));
            List<Stage> stages = new ArrayList<>(glass.size());
            for (Glass g : glass) {
                if (g.t >= length || stages.size() >= Laser.MAX_STAGES) break;
                LaserFilters.pass(light, g.filter, ultraviolet);
                stages.add(new Stage(g.t, light[0], light[1], light[2], light[3]));
            }
            return stages;
        }
    }
}
