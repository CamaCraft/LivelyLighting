package net.cama.livelylighting.client.dynamic;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.client.bloom.Shine;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * A laser (0.12.0, a definition with {@code "shape": "laser"}): a thin beam from its holder's hand along where it points, to
 * the first block or body in the way, and a small light where it lands ({@code client.laser_spot_reach}). The beam lights
 * nothing along its way, so a laser costs one small point light however long it is. Where it lands is traced once a frame
 * with the game's own ray (the crosshair's, so Valkyrien Skies' ships stop it too); the client never loads a chunk for it.
 * Since 0.12.1 the range is 1024 blocks by default: the game's ray goes as far as this client holds chunks, and past them,
 * with Distant Horizons, its own raycast over the terrain it draws there ({@link LaserFar}, asked in the background); without
 * it the beam fades out where the held chunks end.
 *
 * <p>A beam spreads ({@code client.laser_divergence}, milliradians, 0.12.1): it widens with its distance from the hand and
 * dims as it widens, as a real one does, and so does the spot where it lands; near the hand it looks as before.
 *
 * <p>Since 0.12.2: a body stops the beam anywhere along it, not only within 32 blocks ({@link LaserBodies}); stained glass,
 * its panes and Colorful Lighting's other filters colour the beam past them, and tinted glass dims it ({@link LaserFilters}:
 * the beam, the spot where it lands and that spot's light); and a laser whose holder this client can't see (beyond the
 * server's entity range, or this client's light distance) is drawn from what the server tells ({@link FarLaserBeams}).
 *
 * <p>The beam ({@code client.laser_beams}) is drawn after the translucent blocks: a hot core and a soft glow, added to what
 * is behind them without touching the framebuffer's alpha (Fabulous graphics composites by it), a few pixels wide however
 * near or far it is. A bright spot marks where it lands.
 */
public final class Laser {
    /** How far along the beam a body stops it with {@code -Dlivelylighting.laserBodies=near} (the way before 0.12.2), blocks. */
    private static final double BODY_REACH = 32.0;
    /** Beams that pass no closer than this to the camera are not drawn (their light still is; 192 before 0.12.1). */
    private static final double MAX_DRAW_DISTANCE = 512.0;
    /** The beam's own half width at the hand, blocks. */
    private static final double CORE = 0.0015;
    /** The half width at which a spreading beam is half as bright as at the hand, blocks. */
    private static final double HALF_BRIGHT = 0.15;
    /** Distances from the hand where the beam's drawing is cut, so its width and brightness follow their curves. */
    private static final double[] CUTS = {2, 8, 32, 128, 512};
    /** The colour of a laser whose definition and item give none. */
    static final int DEFAULT_RGB = 0xFF2A1E;
    /** The most coloured or dimming blocks one beam passes that count (more pass without changing it further). */
    static final int MAX_STAGES = 8;

    @Nullable
    private final Entity holder;
    private final Level level;
    private final int holderId;
    /** The id of the holder's mount at the bottom (or its own): what shares it never stops the beam; -1 for none. */
    private final int holderRoot;
    private final DynamicLight.Mover eye;
    private final DynamicLight.Mover direction;
    private final double range;
    /** 1 held in the right hand, -1 the left, 0 from the eyes (a helmet) or a frame. */
    private final int side;
    /** Whether the beam shows: off while the light fades out after the laser was switched off. */
    final boolean on;
    final int rgb;

    private long tracedTick = Long.MIN_VALUE;
    private float tracedPt = Float.NaN;
    private Vec3 from = Vec3.ZERO;
    private Vec3 to = Vec3.ZERO;
    private boolean landed;
    /** The beam past the first thing that bends it (0.14.0, {@link LaserPath}); null when it ends where it first lands. */
    @Nullable
    private LaserPath path;
    /** The eye and the beam's direction at the last trace (a gun's: its lens and its barrel's way, 0.12.4). */
    private Vec3 eyeAt = Vec3.ZERO, dirAt = new Vec3(0, 0, 1);
    /** Whether the last trace went along a Point Blank gun's barrel as drawn (0.12.4, {@link HeldPoses#gunAxis}). */
    private boolean alongBarrel;

    // ---- what the beam passes (0.12.2), looked for once in this laser's tick -----------------------------------------------
    private boolean tintLooked;
    private int stages;
    /** Where the beam enters each colouring or dimming block, in the world. */
    @Nullable
    private double[] stageX, stageY, stageZ;
    /** The beam's colour after each (0 to 1) and the share of its light it still has. */
    @Nullable
    private float[] stageR, stageG, stageB, stageShare;

    Laser(Entity holder, DynamicLight.Mover eye, DynamicLight.Mover direction, double range, int side, boolean on, int rgb) {
        this.holder = holder;
        this.level = holder.level();
        this.holderId = holder.getId();
        this.holderRoot = holder.getVehicle() == null ? -1 : holder.getRootVehicle().getId();
        this.eye = eye;
        this.direction = direction;
        this.range = Math.max(1.0, range);
        this.side = side;
        this.on = on;
        this.rgb = rgb;
    }

    /** A laser whose holder this client doesn't know (0.12.2, {@link FarLaserBeams}): drawn from its eye. */
    Laser(Level level, int holderId, DynamicLight.Mover eye, DynamicLight.Mover direction, double range, boolean on, int rgb) {
        this.holder = null;
        this.level = level;
        this.holderId = holderId;
        this.holderRoot = -1;
        this.eye = eye;
        this.direction = direction;
        this.range = Math.max(1.0, range);
        this.side = 0;
        this.on = on;
        this.rgb = rgb;
    }

    /** Where the light of the landing spot sits: a little short of what the beam landed on, or the beam's end in the open. */
    Vec3 spot(float pt) {
        trace(pt);
        Vec3 bent = path == null ? null : path.spot();
        if (bent != null) return bent;
        if (!landed) return to;
        Vec3 d = to.subtract(from);
        double len = d.length();
        return len < 1.0e-6 ? to : to.subtract(d.scale(Math.min(0.3, len * 0.5) / len));
    }

    /** Which of HeldPoses' catches {@link #from} was taken with (0.12.2). */
    private long fromVersion = Long.MIN_VALUE;

    /** Where the beam starts: the drawn item's lens or the hand's place, then a gun aimed down its sights (0.12.1). */
    private Vec3 start(Vec3 e, Vec3 d, float pt) {
        fromVersion = HeldPoses.version();
        // a gun aimed down its sights draws its laser from under the middle of the view (0.12.1, compat.pointblank.PointBlankAim);
        // where the gun's attachment itself was caught as drawn (0.12.3, compat.pointblank.GunPoses), from under its barrel, raised,
        // swaying and recoiling with the gun, and that place wins
        return holder != null && net.cama.livelylighting.compat.pointblank.PointBlankAim.LOADED && !HeldPoses.caught(holder, side)
                ? net.cama.livelylighting.compat.pointblank.PointBlankAim.origin(holder, origin(e, d, pt), e, d, pt) : origin(e, d, pt);
    }

    /** Traces the beam at this moment of the frame, once: the light and the drawing ask for the same moment. */
    private void trace(float pt) {
        long tick = level.getGameTime();
        if (tick == tracedTick && pt == tracedPt) {
            // the holder's item may have been drawn since (0.12.2, HeldPoses): the beam starts at its lens as drawn now
            if (holder == null || fromVersion == HeldPoses.version()) return;
            if (!alongBarrel) {
                from = start(eyeAt, dirAt, pt);
                return;
            }
            // a gun's beam goes along its barrel (0.12.4): traced again only when the gun was drawn turned or moved since
            Vec3 axis = HeldPoses.gunAxis(holder, side, pt);
            Vec3 lens = axis == null ? null : HeldPoses.origin(holder, side, pt);
            if (axis != null && lens != null && axis.dot(dirAt) > 0.9999995 && lens.distanceToSqr(eyeAt) < 4.0e-4) {
                fromVersion = HeldPoses.version();
                from = lens;
                return;
            }
        }
        tracedTick = tick;
        tracedPt = pt;
        Vec3 e = eye.at(pt);
        Vec3 d = direction.at(pt);
        if (d == null || d.lengthSqr() < 1.0e-8) d = holder != null ? holder.getLookAngle() : new Vec3(0, 0, 1);
        d = d.normalize();
        // a Point Blank gun's laser goes along its barrel from the attachment, as the gun is drawn this frame (0.12.4): it sways,
        // bobs, recoils and is lowered with the gun, and lands where the barrel points, as the viewer sees it held (first person
        // for the holder, third person for everyone else); before, it went from the attachment to where the holder looked
        alongBarrel = false;
        if (holder != null) {
            Vec3 axis = HeldPoses.gunAxis(holder, side, pt);
            Vec3 lens = axis == null ? null : HeldPoses.origin(holder, side, pt);
            if (lens != null) {
                e = lens;
                d = axis;
                alongBarrel = true;
            }
        }
        boolean hit;
        Vec3 stop;
        // how far along the beam this client has blocks to look at (where the colouring glass can be)
        double blocksTo;
        BlockHitResult on = null;
        if (holder == null) {
            // a far holder (0.12.2): its own place is past the held chunks; the game's ray over the stretch of the beam this
            // client holds, Distant Horizons' over the rest
            double sky = skyReach(level, e, d, range);
            double[] span = heldSpan(level, e, d, Math.min(range, sky));
            double best = Double.NaN;
            if (span != null) {
                BlockHitResult block = level.clip(new ClipContext(e.add(d.scale(span[0])), e.add(d.scale(span[1])),
                        ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, (Entity) null));
                if (block.getType() != HitResult.Type.MISS) {
                    best = block.getLocation().distanceTo(e);
                    on = block;
                }
            }
            if (LaserFar.LOADED) {
                double far = LaserFar.distance(((long) holderId << 2) | 1, tick, e, d, 0.0, Double.isNaN(best) ? Math.min(range, sky) : best);
                if (!Double.isNaN(far) && (Double.isNaN(best) || far < best)) {
                    best = far;
                    on = null;
                }
            }
            hit = !Double.isNaN(best);
            stop = e.add(d.scale(hit ? best : range));
            blocksTo = span == null ? 0.0 : Math.min(span[1], hit ? best : range);
        } else {
            // the game's ray as far as this client holds chunks: past them it has no blocks, and would pass through; one ray for
            // a beam that hasn't moved or turned (0.12.4, Clip): a tick's light, Colorful Lighting's tick and its frames asked
            // the same beam's ray again and again
            Clip clip = Clip.of(((long) holderId << 2) | (side + 1), tick, e, d, range);
            double held;
            if (clip.fresh) {
                held = loadedReach(level, e, d, range);
                Vec3 end = e.add(d.scale(held));
                // aimed from the eye, as the crosshair is; blocks without a shape (grass, flowers), glass and liquids let it through
                BlockHitResult block = level.clip(new ClipContext(e, end, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, holder));
                clip.held = held;
                clip.hit = block.getType() != HitResult.Type.MISS;
                clip.at = block.getLocation();
                clip.block = block;
                clip.fresh = false;
            }
            held = clip.held;
            hit = clip.hit;
            Vec3 end = e.add(d.scale(held));
            if (hit) {
                stop = clip.at;
                on = clip.block;
            } else if (held < range) {
                // past the held chunks: Distant Horizons' terrain, as last answered (LaserFar); without it the beam ends here
                double sky = skyReach(level, e, d, range);
                double far = LaserFar.LOADED && held < sky
                        ? LaserFar.distance(((long) holderId << 2) | (side + 1), tick, e, d, held, sky) : Double.NaN;
                hit = !Double.isNaN(far);
                stop = e.add(d.scale(hit ? far : LaserFar.LOADED ? range : held));
            } else {
                stop = end;
            }
            blocksTo = Math.min(held, e.distanceTo(stop));
        }
        double reach = e.distanceTo(stop);
        if (reach > 0.25) {
            if (LaserBodies.nearOnly()) {
                // the way before 0.12.2: the game's search for bodies, within 32 blocks of the eye
                double bodyReach = Math.min(reach, BODY_REACH);
                Vec3 bodyEnd = e.add(d.scale(bodyReach));
                EntityHitResult body = holder == null ? null : ProjectileUtil.getEntityHitResult(holder, e, bodyEnd,
                        new AABB(e, bodyEnd).inflate(1.0), Laser::stops, bodyReach * bodyReach);
                if (body != null) {
                    stop = body.getLocation();
                    hit = true;
                    on = null;
                }
            } else {
                double body = LaserBodies.hit(level, e, d, reach, holderId, holderRoot);
                if (!Double.isNaN(body)) {
                    stop = e.add(d.scale(body));
                    hit = true;
                    on = null;
                }
            }
        }
        LaserPath.Hit bend = null;
        if (LaserPath.enabled() && !LightData.isAbsorber(rgb)) {
            bend = LaserPath.first(level, e, d, Math.min(blocksTo, e.distanceTo(stop)));
            if (bend != null) {
                stop = e.add(d.scale(bend.t()));
                hit = true;
            } else if (on != null) {
                bend = LaserPath.on(level, on, e);
            }
        }
        if (!tintLooked) {
            tintLooked = true;
            tint(e, d, Math.min(blocksTo, e.distanceTo(stop)));
        }
        eyeAt = e;
        dirAt = d;
        path = null;
        if (bend != null) {
            double travelled = e.distanceTo(stop);
            float[] light = own();
            int last = lastStage(travelled);
            if (last >= 0) light = new float[]{stageR[last], stageG[last], stageB[last], stageShare[last]};
            path = LaserPath.follow(level, bend, stop, d, travelled, range, light, rgb == LightData.BLACKLIGHT);
        }
        // the drawn item's lens, a gun's sights (start)
        from = start(e, d, pt);
        to = stop;
        landed = hit;
    }

    private static boolean stops(Entity entity) {
        return !entity.isSpectator() && entity.isPickable();
    }

    /**
     * The last block ray of each held beam (0.12.4): the same ray is answered from it while the beam starts at the same place
     * and points the same way, for up to {@link #CLIP_TICKS} ticks (a block placed in a still beam's way shows that much later).
     * A beam's light, Colorful Lighting's tick and its frames each ask for it, three or four rays a tick for one beam, and with
     * Valkyrien Skies each of them looks through the ships as well.
     * {@code -Dlivelylighting.laserClipCache=false} rays every time, as before. The render thread only.
     */
    private static final class Clip {
        static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Clip> BY_BEAM = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        static long pruned;
        long tick;
        double ex, ey, ez, dx, dy, dz, range;
        boolean fresh = true, hit;
        double held;
        Vec3 at = Vec3.ZERO;
        @Nullable
        BlockHitResult block;

        static Clip of(long key, long tick, Vec3 e, Vec3 d, double range) {
            if ("false".equalsIgnoreCase(System.getProperty("livelylighting.laserClipCache"))) return new Clip();
            if (tick - pruned > 200 || tick < pruned) {
                pruned = tick;
                BY_BEAM.long2ObjectEntrySet().removeIf(en -> tick - en.getValue().tick > 200 || en.getValue().tick > tick);
            }
            Clip c = BY_BEAM.get(key);
            if (c == null) BY_BEAM.put(key, c = new Clip());
            boolean same = !c.fresh && tick >= c.tick && tick - c.tick <= CLIP_TICKS && c.range == range
                    && Math.abs(c.ex - e.x) < 1.0e-5 && Math.abs(c.ey - e.y) < 1.0e-5 && Math.abs(c.ez - e.z) < 1.0e-5
                    && c.dx * d.x + c.dy * d.y + c.dz * d.z > 1.0 - 1.0e-10;
            if (same) return c;
            c.fresh = true;
            c.tick = tick;
            c.ex = e.x;
            c.ey = e.y;
            c.ez = e.z;
            c.dx = d.x;
            c.dy = d.y;
            c.dz = d.z;
            c.range = range;
            return c;
        }
    }

    /** How many ticks a still beam's block ray is kept. */
    private static final int CLIP_TICKS = 4;

    /**
     * How far along the beam this client holds chunks, up to {@code max}: the columns are looked at eight blocks apart, and the
     * answer is the last sample still held, so the game's ray never runs into a column the client lacks.
     */
    static double loadedReach(Level level, Vec3 e, Vec3 d, double max) {
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        if (h < 1.0e-4) return max;
        double step = 8.0 / h;
        net.minecraft.world.level.chunk.ChunkSource chunks = level.getChunkSource();
        int lastX = Integer.MIN_VALUE, lastZ = Integer.MIN_VALUE;
        for (double t = 0.0; t < max + step; t += step) {
            double at = Math.min(t, max);
            int cx = net.minecraft.util.Mth.floor(e.x + d.x * at) >> 4, cz = net.minecraft.util.Mth.floor(e.z + d.z * at) >> 4;
            if (cx == lastX && cz == lastZ) continue;
            lastX = cx;
            lastZ = cz;
            if (!chunks.hasChunk(cx, cz)) return Math.max(0.0, t - step);
        }
        return max;
    }

    /**
     * The stretch of the beam within {@code max} where this client holds the chunks, {start, end} as distances from {@code e},
     * looked at eight blocks apart from the first held sample to the next one not held; null for none (0.12.2, a far laser).
     */
    @Nullable
    private static double[] heldSpan(Level level, Vec3 e, Vec3 d, double max) {
        net.minecraft.world.level.chunk.ChunkSource chunks = level.getChunkSource();
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        if (h < 1.0e-4) {
            return chunks.hasChunk(net.minecraft.util.Mth.floor(e.x) >> 4, net.minecraft.util.Mth.floor(e.z) >> 4) ? new double[]{0.0, max} : null;
        }
        double step = 8.0 / h;
        double start = Double.NaN;
        for (double t = 0.0; t < max + step; t += step) {
            double at = Math.min(t, max);
            boolean held = chunks.hasChunk(net.minecraft.util.Mth.floor(e.x + d.x * at) >> 4, net.minecraft.util.Mth.floor(e.z + d.z * at) >> 4);
            if (Double.isNaN(start)) {
                if (held) start = at;
            } else if (!held) {
                double end = Math.max(start, at - step);
                return end - start < 0.5 ? null : new double[]{start, end};
            }
        }
        return Double.isNaN(start) || max - start < 0.5 ? null : new double[]{start, max};
    }

    /** How far along the beam there can be terrain at all (inside the level's build height), up to {@code max}. */
    private static double skyReach(Level level, Vec3 e, Vec3 d, double max) {
        double top = level.getMaxBuildHeight(), bottom = level.getMinBuildHeight();
        if (d.y > 1.0e-6) return e.y >= top ? 0.0 : Math.min(max, (top - e.y) / d.y);
        if (d.y < -1.0e-6) return e.y <= bottom ? 0.0 : Math.min(max, (bottom - e.y) / d.y);
        return max;
    }

    /**
     * Where the beam is drawn from: the holding hand, a little ahead and below the eyes; a frame's own place. The hand's side is
     * the holder's right as its yaw has it (0.12.1): it was taken from the beam across the world's up, which shrinks to nothing
     * looking straight down and turns with the smallest sway of the look there (and at the vertical fell back to the world's
     * east whichever way the holder faced), so a laser pointed at the feet was drawn from the wrong side.
     */
    private Vec3 origin(Vec3 e, Vec3 d, float pt) {
        if (!(holder instanceof LivingEntity)) return e;
        // an armor stand's beam is traced from its item's lens already (0.12.2, HeldPoses.standLens)
        if (holder instanceof net.minecraft.world.entity.decoration.ArmorStand) return e;
        // the lens of the item as it was drawn in the hand (0.12.2, HeldPoses); the fixed place below where nothing was caught
        Vec3 drawn = HeldPoses.origin(holder, side, pt);
        if (drawn != null) return drawn;
        if (side == 0) return e.add(d.scale(0.3));
        if ("false".equalsIgnoreCase(System.getProperty("livelylighting.laserSideFromYaw"))) {
            // the way before (for tests): across the world's up from the beam
            Vec3 right = d.cross(new Vec3(0, 1, 0));
            right = right.lengthSqr() < 1.0e-4 ? new Vec3(1, 0, 0) : right.normalize();
            Vec3 up = right.cross(d);
            return e.add(d.scale(0.45)).add(right.scale(0.3 * side)).add(up.scale(-0.25));
        }
        // yaw 0 faces +z, and the right hand is then at -x
        double yaw = Math.toRadians(holder.getViewYRot(Math.min(1.0f, pt)));
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        // up on the holder's view: square to the beam and to the right
        double ux = -d.y * rz, uy = rz * d.x - rx * d.z, uz = rx * d.y;
        double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (ul > 1.0e-6) {
            ux /= ul;
            uy /= ul;
            uz /= ul;
        } else {
            ux = 0;
            uy = 1;
            uz = 0;
        }
        double ahead = 0.45, across = 0.3 * side, below = -0.25;
        return new Vec3(e.x + d.x * ahead + rx * across + ux * below, e.y + d.y * ahead + uy * below, e.z + d.z * ahead + rz * across + uz * below);
    }

    // ---- glass along the beam (0.12.2) -----------------------------------------------------------------------------------

    /**
     * Looks for the blocks that colour or dim the beam along its first {@code length} blocks from {@code e}: in the world, and
     * on every Valkyrien Skies ship in the way (in the ship's own blocks, the beam taken into its frame). A chunk section is
     * only looked into when its palette holds such a block at all ({@code maybeHas}), so a beam through open air or plain
     * terrain costs a look at each section's palette. Then the colours after each, from the laser's own.
     */
    private void tint(Vec3 e, Vec3 d, double length) {
        if (length < 0.5 || LightData.isAbsorber(rgb)) return;
        Passes passes = new Passes();
        walkSections(level, e.x, e.y, e.z, d.x, d.y, d.z, 0.0, length, 1.0, passes);
        if (net.camacraft.camafy.compat.vs.Ships.available()) {
            Vec3 end = e.add(d.scale(length));
            List<net.camacraft.camafy.compat.vs.ShipRef> ships = net.camacraft.camafy.compat.vs.Ships.intersecting(level, new AABB(e, end).inflate(0.5));
            for (net.camacraft.camafy.compat.vs.ShipRef ship : ships) {
                Vec3 se = ship.toShip(e), sEnd = ship.toShip(end);
                if (se == null || sEnd == null) continue;
                Vec3 sd = sEnd.subtract(se);
                double sl = sd.length();
                if (sl < 1.0e-6) continue;
                sd = sd.scale(1.0 / sl);
                // the ship's distances back to the world's along the beam
                walkSections(level, se.x, se.y, se.z, sd.x, sd.y, sd.z, 0.0, sl, length / sl, passes);
            }
        }
        if (passes.n == 0) return;
        passes.sort();
        int n = Math.min(passes.n, MAX_STAGES);
        stageX = new double[n];
        stageY = new double[n];
        stageZ = new double[n];
        stageR = new float[n];
        stageG = new float[n];
        stageB = new float[n];
        stageShare = new float[n];
        float[] light = own();
        boolean blacklight = rgb == LightData.BLACKLIGHT;
        for (int i = 0; i < n; i++) {
            LaserFilters.Filter f = passes.filter[i];
            LaserFilters.pass(light, f, blacklight);
            double t = passes.t[i];
            stageX[i] = e.x + d.x * t;
            stageY[i] = e.y + d.y * t;
            stageZ[i] = e.z + d.z * t;
            stageR[i] = light[0];
            stageG[i] = light[1];
            stageB[i] = light[2];
            stageShare[i] = light[3];
        }
        stages = n;
    }

    /** The laser's own colour, its brightest part 1, at full strength: red, green, blue, share. */
    private float[] own() {
        int shown = rgb < 0 ? DEFAULT_RGB : LightData.shown(rgb);
        float r = ((shown >> 16) & 0xFF) / 255f, g = ((shown >> 8) & 0xFF) / 255f, b = (shown & 0xFF) / 255f;
        float peak = Math.max(r, Math.max(g, b));
        return peak > 1.0e-3f ? new float[]{r / peak, g / peak, b / peak, 1f} : new float[]{1f, 1f, 1f, 1f};
    }

    /** The colouring blocks found along a beam: where it enters each (from the eye) and what it is. */
    private static final class Passes {
        double[] t = new double[4];
        LaserFilters.Filter[] filter = new LaserFilters.Filter[4];
        int n;

        void add(double at, LaserFilters.Filter f) {
            if (n == t.length) {
                t = java.util.Arrays.copyOf(t, n * 2);
                filter = java.util.Arrays.copyOf(filter, n * 2);
            }
            t[n] = at;
            filter[n] = f;
            n++;
        }

        void sort() {
            for (int i = 1; i < n; i++) {
                double at = t[i];
                LaserFilters.Filter f = filter[i];
                int j = i - 1;
                while (j >= 0 && t[j] > at) {
                    t[j + 1] = t[j];
                    filter[j + 1] = filter[j];
                    j--;
                }
                t[j + 1] = at;
                filter[j + 1] = f;
            }
        }
    }

    /**
     * Walks the chunk sections the line from (ox, oy, oz) along the unit (dx, dy, dz) crosses between {@code t0} and
     * {@code t1}, and in each whose palette holds a colouring block, the blocks; adds every such block whose shape the line
     * crosses, at {@code scale} times its distance along the line.
     */
    private static void walkSections(Level level, double ox, double oy, double oz, double dx, double dy, double dz, double t0, double t1,
                                     double scale, Passes passes) {
        net.minecraft.world.level.chunk.ChunkSource source = level.getChunkSource();
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        walk(ox, oy, oz, dx, dy, dz, t0, t1, 4, (sx, sy, sz, in, out) -> {
            int index = level.getSectionIndexFromSectionY(sy);
            if (index < 0 || index >= level.getSectionsCount()) return true;
            net.minecraft.world.level.chunk.ChunkAccess chunk = source.getChunk(sx, sz, net.minecraft.world.level.chunk.ChunkStatus.FULL, false);
            if (chunk == null) return true;
            net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(index);
            if (section == null || section.hasOnlyAir() || !section.maybeHas(LaserFilters::acts)) return true;
            walkBlocks(sx, sy, sz, ox, oy, oz, dx, dy, dz, in, out, (x, y, z, cin, cout) -> {
                net.minecraft.world.level.block.state.BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                LaserFilters.Filter f = LaserFilters.of(state);
                if (LaserFilters.none(f)) return true;
                pos.set(x, y, z);
                net.minecraft.world.phys.shapes.VoxelShape shape = state.getShape(level, pos);
                if (shape.isEmpty()) return true;
                double a = Math.max(t0, cin - 1.0e-4), b = Math.min(t1, cout + 1.0e-4);
                Vec3 pa = new Vec3(ox + dx * a, oy + dy * a, oz + dz * a), pb = new Vec3(ox + dx * b, oy + dy * b, oz + dz * b);
                BlockHitResult crossed = shape.clip(pa, pb, pos);
                if (crossed == null) return true;
                Vec3 at = crossed.getLocation();
                double t = (at.x - ox) * dx + (at.y - oy) * dy + (at.z - oz) * dz;
                passes.add(t * scale, f);
                return true;
            });
            return true;
        });
    }

    /** A cell a line passes, with the distances along the line where it enters and leaves it; false stops the walk. */
    @FunctionalInterface
    interface Cells {
        boolean visit(int x, int y, int z, double in, double out);
    }

    /** Every cell of size {@code 1 << shift} the line from (ox, oy, oz) along the unit (dx, dy, dz) crosses from t0 to t1. */
    static void walk(double ox, double oy, double oz, double dx, double dy, double dz, double t0, double t1, int shift, Cells cells) {
        double size = 1 << shift;
        double px = ox + dx * t0, py = oy + dy * t0, pz = oz + dz * t0;
        int x = net.minecraft.util.Mth.floor(px) >> shift, y = net.minecraft.util.Mth.floor(py) >> shift, z = net.minecraft.util.Mth.floor(pz) >> shift;
        int stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0, stepY = dy > 0 ? 1 : dy < 0 ? -1 : 0, stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double inf = Double.POSITIVE_INFINITY;
        double deltaX = stepX == 0 ? inf : size / Math.abs(dx), deltaY = stepY == 0 ? inf : size / Math.abs(dy), deltaZ = stepZ == 0 ? inf : size / Math.abs(dz);
        double maxX = stepX == 0 ? inf : t0 + ((stepX > 0 ? (x + 1) * size : x * size) - px) / dx;
        double maxY = stepY == 0 ? inf : t0 + ((stepY > 0 ? (y + 1) * size : y * size) - py) / dy;
        double maxZ = stepZ == 0 ? inf : t0 + ((stepZ > 0 ? (z + 1) * size : z * size) - pz) / dz;
        double in = t0;
        for (int guard = 0; guard < 8192 && in < t1; guard++) {
            double out = Math.min(Math.min(maxX, maxY), Math.min(maxZ, t1));
            if (!cells.visit(x, y, z, in, out) || out >= t1) return;
            if (maxX <= maxY && maxX <= maxZ) {
                x += stepX;
                maxX += deltaX;
            } else if (maxY <= maxZ) {
                y += stepY;
                maxY += deltaY;
            } else {
                z += stepZ;
                maxZ += deltaZ;
            }
            in = out;
        }
    }

    /**
     * The blocks of one chunk section along a line, {@code in} to {@code out} blocks along it. At the section's edge rounding can
     * put the line a hair into the section beside it, whose blocks this one can't answer for: those are left out.
     */
    static void walkBlocks(int sx, int sy, int sz, double ox, double oy, double oz, double dx, double dy, double dz, double in, double out, Cells cells) {
        walk(ox, oy, oz, dx, dy, dz, in, out, 0, (x, y, z, a, b) -> x >> 4 != sx || y >> 4 != sy || z >> 4 != sz || cells.visit(x, y, z, a, b));
    }

    /**
     * The colour of the light where the beam lands, as {@code 0xRRGGBB}: the laser's own ({@code own}, as given) when nothing
     * on the way changed it; traced at the tick's own moment (0.12.2).
     */
    int landingRgb(int own) {
        trace(1.0f);
        int last = lastStage(eyeAt.distanceTo(to));
        if (rgb == LightData.BLACKLIGHT || LightData.isAbsorber(rgb)) return own;
        if (path != null && path.spot() != null) {
            // unchanged by glass on the way, the colour as given
            float[] mine = own(), light = path.landing();
            if (light[0] == mine[0] && light[1] == mine[1] && light[2] == mine[2]) return own;
            return (Math.round(light[0] * 255f) << 16) | (Math.round(light[1] * 255f) << 8) | Math.round(light[2] * 255f);
        }
        if (last < 0) return own;
        int r = Math.round(stageR[last] * 255f), g = Math.round(stageG[last] * 255f), b = Math.round(stageB[last] * 255f);
        return (r << 16) | (g << 8) | b;
    }

    /** The share of its light the beam still has where it lands (1 with nothing in the way), at the tick's own moment. */
    float landingShare() {
        trace(1.0f);
        int last = lastStage(eyeAt.distanceTo(to));
        tickShare = Math.max(0.01f, path != null && path.spot() != null ? path.landing()[3] : last < 0 ? 1f : stageShare[last]);
        return tickShare;
    }

    /** What {@link #landingShare} last answered: the spot light's level is the beam's times it. */
    private float tickShare = 1f;

    /** The last colouring block the beam enters before {@code reach} blocks from the eye; -1 for none. */
    private int lastStage(double reach) {
        int last = -1;
        for (int i = 0; i < stages; i++) {
            double dx = stageX[i] - eyeAt.x, dy = stageY[i] - eyeAt.y, dz = stageZ[i] - eyeAt.z;
            if (dx * dirAt.x + dy * dirAt.y + dz * dirAt.z < reach - 1.0e-3) last = i;
        }
        return last;
    }

    /** For tests: where the beam was last drawn from and to, at the moment {@code pt} of this tick. */
    public Vec3[] beamAt(float pt) {
        trace(pt);
        return new Vec3[]{from, to};
    }

    /** For tests: whether the beam landed on something at the moment {@code pt} of this tick (false: it ends in the open). */
    public boolean landedAt(float pt) {
        trace(pt);
        return landed;
    }

    /**
     * For tests (0.12.2): the colouring blocks the beam passes before it lands, one row each: {distance from the eye, red, green,
     * blue (0 to 1), share of light left}.
     */
    public double[][] stagesAt(float pt) {
        trace(pt);
        int last = lastStage(eyeAt.distanceTo(to));
        double[][] out = new double[last + 1][];
        for (int i = 0; i <= last; i++) {
            double t = (stageX[i] - eyeAt.x) * dirAt.x + (stageY[i] - eyeAt.y) * dirAt.y + (stageZ[i] - eyeAt.z) * dirAt.z;
            out[i] = new double[]{t, stageR[i], stageG[i], stageB[i], stageShare[i]};
        }
        return out;
    }

    /** For tests (0.14.0): the pieces after the first bend, one row each: {from x, y, z, to x, y, z, red, green, blue, share, landed}. */
    public double[][] legsAt(float pt) {
        trace(pt);
        if (path == null) return new double[0][];
        double[][] out = new double[path.legs.size()][];
        for (int i = 0; i < out.length; i++) {
            LaserPath.Leg leg = path.legs.get(i);
            Vec3 end = leg.end();
            out[i] = new double[]{leg.from().x, leg.from().y, leg.from().z, end.x, end.y, end.z, leg.r(), leg.g(), leg.b(), leg.share(), leg.landed() ? 1 : 0};
        }
        return out;
    }

    /** The holder's network id (a far laser's too). */
    public int holderId() {
        return holderId;
    }

    /**
     * The share of a beam drawn before the translucent blocks (0.12.2): the rest is drawn after them, as before. Glass writes
     * the depth it is drawn at, so a beam drawn only after it was hidden behind every pane, and the colour a beam takes past
     * stained glass showed only from the far side. Drawn in two halves, a beam with nothing in front of it is as bright as
     * before, one behind glass shows at half strength through the glass's own tint, one under water through the water.
     * {@code -Dlivelylighting.laserBehindGlass=false} draws it after the translucent blocks alone, as before.
     */
    private static final float BEFORE_GLASS = 0.5f;

    static void render(RenderLevelStageEvent event) {
        boolean before = event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES;
        if (!before && event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        boolean split = !"false".equalsIgnoreCase(System.getProperty("livelylighting.laserBehindGlass"));
        if (before && !split) return;
        float weight = !split ? 1f : before ? BEFORE_GLASS : 1f - BEFORE_GLASS;
        if (!ClientLights.drawing()) return;
        List<DynamicLight> lights = ClientLights.lights();
        List<Laser> far = FarLaserBeams.lasers();
        if (lights.isEmpty() && far.isEmpty()) return;
        LivelyConfig config = LivelyConfig.get();
        boolean beams = config.client.laser_beams;
        float opacity = (float) Math.max(0.0, Math.min(1.0, config.client.laser_beam_opacity));
        // the beam's spread, radians
        double spread = Math.max(0.0, Math.min(20.0, config.client.laser_divergence)) / 1000.0;
        Vec3 cam = event.getCamera().getPosition();
        Vector3f leftF = event.getCamera().getLeftVector(), upF = event.getCamera().getUpVector();
        Vec3 left = new Vec3(leftF.x(), leftF.y(), leftF.z()), up = new Vec3(upF.x(), upF.y(), upF.z());
        float pt = event.getPartialTick();
        Matrix4f pose = event.getPoseStack().last().pose();
        // the frame's fog as the terrain has it at this pass (0.12.4): a weather's fog (More Weathers through Camafy), water,
        // lava, blindness; the beam and its spots fade into it as the blocks round them do
        FOG.take();
        Drawing drawing = new Drawing(pose, cam, left, up, pt, beams, opacity * weight, spread, weight);
        it.unimi.dsi.fastutil.ints.IntOpenHashSet drawn = far.isEmpty() ? null : new it.unimi.dsi.fastutil.ints.IntOpenHashSet();
        for (DynamicLight light : lights) {
            Laser laser = light.laser;
            if (laser == null || !laser.on || light.level <= 0f) continue;
            if (drawn != null) drawn.add(laser.holderId);
            // the light's level is the spot's, dimmed by the glass on the way: the beam's own is that before it (0.12.2)
            drawing.draw(laser, Math.min(1f, light.level / laser.tickShare / 10f));
        }
        // the lasers of holders this client doesn't see, from the server (0.12.2); one this client draws itself is left
        for (Laser laser : far) {
            if (drawn != null && drawn.contains(laser.holderId)) continue;
            drawing.draw(laser, FarLaserBeams.strength(laser));
        }
        drawing.finish();
    }

    /** One frame's drawing of the beams: begun at the first beam that shows, ended once. */
    private static final class Drawing {
        final Matrix4f pose;
        final Vec3 cam, left, up;
        final float pt;
        final boolean beams;
        final float opacity;
        final double spread;
        BufferBuilder buf;

        /** The share of the beam this pass draws (its spots too; the beam's own opacity carries it already). */
        final float weight;

        Drawing(Matrix4f pose, Vec3 cam, Vec3 left, Vec3 up, float pt, boolean beams, float opacity, double spread, float weight) {
            this.weight = weight;
            this.pose = pose;
            this.cam = cam;
            this.left = left;
            this.up = up;
            this.pt = pt;
            this.beams = beams;
            this.opacity = opacity;
            this.spread = spread;
        }

        void draw(Laser laser, float level) {
            // a beam that absorbs shows no light in the air, and nothing adds a dark spot
            if (LightData.isAbsorber(laser.rgb) || level <= 0f) return;
            laser.trace(pt);
            Vec3 a = laser.from.subtract(cam), b = laser.to.subtract(cam);
            Vec3 axis = b.subtract(a);
            double len = axis.length();
            // ultraviolet is hardly seen in the air
            float strength = level * (laser.rgb == LightData.BLACKLIGHT ? 0.4f : 1f);
            if (laser.path != null) {
                for (LaserPath.Leg leg : laser.path.legs) leg(leg, strength);
            }
            if (len < 1.0e-3) return;
            Vec3 dir = axis.scale(1.0 / len);
            if (!near(a, dir, len)) return;
            begin();
            boolean blacklight = laser.rgb == LightData.BLACKLIGHT;
            int shown = laser.rgb < 0 ? DEFAULT_RGB : LightData.shown(laser.rgb);
            float r = ((shown >> 16) & 0xFF) / 255f, g = ((shown >> 8) & 0xFF) / 255f, bl = (shown & 0xFF) / 255f;
            float share = 1f;
            double s0 = 0.0;
            Vec3 start = laser.from;
            int last = laser.lastStage(laser.eyeAt.distanceTo(laser.to));
            for (int i = 0; i <= last + 1; i++) {
                double s1 = len;
                if (i <= last) {
                    // where the beam as drawn enters the block
                    s1 = Math.max(s0, Math.min(len, (laser.stageX[i] - start.x) * dir.x + (laser.stageY[i] - start.y) * dir.y + (laser.stageZ[i] - start.z) * dir.z));
                }
                if (beams && s1 > s0) beam(buf, pose, a, dir, s0, s1, len, laser.landed, spread, r, g, bl, opacity * strength * share);
                if (i <= last) {
                    // a faint glint where the beam meets the glass
                    spotMark(buf, pose, a.add(dir.scale(s1)), left, up, r, g, bl, strength * share * 0.3f * weight, halfWidth(s1, spread));
                    if (!blacklight) {
                        r = laser.stageR[i];
                        g = laser.stageG[i];
                        bl = laser.stageB[i];
                    }
                    share = laser.stageShare[i];
                }
                s0 = s1;
            }
            if (!laser.landed) return;
            // where it only bends, a glint
            float mark = laser.path != null ? 0.3f : (float) Math.max(0.3, shine(len, spread));
            spotMark(buf, pose, b, left, up, r, g, bl, strength * share * weight * mark, halfWidth(len, spread));
        }

        /** A piece of the beam past a bend (0.14.0): as wide and as bright there as the way it has come leaves it. */
        private void leg(LaserPath.Leg leg, float strength) {
            Vec3 at = leg.from().subtract(cam), dir = leg.dir();
            if (!near(at, dir, leg.length())) return;
            begin();
            Vec3 a = at.subtract(dir.scale(leg.at()));
            double len = leg.at() + leg.length(), s0 = leg.at();
            LaserPath.Stage light = new LaserPath.Stage(0.0, leg.r(), leg.g(), leg.b(), leg.share());
            for (LaserPath.Stage next : leg.stages()) {
                piece(a, dir, s0, leg.at() + next.t(), len, leg.landed(), light, strength);
                s0 = leg.at() + next.t();
                spotMark(buf, pose, a.add(dir.scale(s0)), left, up, light.r(), light.g(), light.b(), strength * light.share() * 0.3f * weight, halfWidth(s0, spread));
                light = next;
            }
            piece(a, dir, s0, len, len, leg.landed(), light, strength);
            if (!leg.landed()) return;
            float mark = leg.bends() ? 0.3f : (float) Math.max(0.3, shine(len, spread));
            spotMark(buf, pose, a.add(dir.scale(len)), left, up, light.r(), light.g(), light.b(), strength * light.share() * weight * mark, halfWidth(len, spread));
        }

        private void piece(Vec3 a, Vec3 dir, double from, double to, double len, boolean landed, LaserPath.Stage light, float strength) {
            if (beams && to > from) beam(buf, pose, a, dir, from, to, len, landed, spread, light.r(), light.g(), light.b(), opacity * strength * light.share());
        }

        /** Whether a line passes near enough to the camera to be drawn. */
        private static boolean near(Vec3 a, Vec3 dir, double len) {
            double t = Math.max(0.0, Math.min(len, -a.dot(dir)));
            return a.add(dir.scale(t)).lengthSqr() <= MAX_DRAW_DISTANCE * MAX_DRAW_DISTANCE;
        }

        private void begin() {
            if (buf == null) {
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                RenderSystem.enableBlend();
                // added to the colour, the framebuffer's alpha left as it is
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
                RenderSystem.disableCull();
                RenderSystem.depthMask(false);
                RenderSystem.enableDepthTest();
                buf = Tesselator.getInstance().getBuilder();
                buf.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            }
        }

        void finish() {
            if (buf == null) return;
            Shine.laser(weight, () -> BufferUploader.drawWithShader(buf.end()));
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    /**
     * The beam from {@code sFrom} to {@code sTo} blocks along {@code dir} from {@code a} (camera-relative, at the hand), of a
     * beam {@code len} long: a soft glow, then a hot core a little whiter than the light. It is drawn in pieces cut at
     * {@link #CUTS}, each as wide as the larger of a few pixels and the beam's spread there, and as bright as its spread leaves
     * it; a beam that lands nowhere fades out over its last quarter.
     */
    private static void beam(BufferBuilder buf, Matrix4f pose, Vec3 a, Vec3 dir, double sFrom, double sTo, double len, boolean landed,
                             double spread, float r, float g, float bl, float alpha) {
        double fadeFrom = landed ? len : len * 0.75;
        // in fog (0.12.4) only the stretch of the beam within the fog's end of the camera shows, drawn in pieces short enough
        // for its fading to follow the fog's (a vertex's fog is worked out at each end of a piece)
        double fogPiece = Double.POSITIVE_INFINITY;
        if (FOG.on) {
            if (FOG.strength >= 0.999f) {
                double tc = -(a.x * dir.x + a.y * dir.y + a.z * dir.z);
                double cx = a.x + dir.x * tc, cy = a.y + dir.y * tc, cz = a.z + dir.z * tc;
                double near2 = cx * cx + cy * cy + cz * cz, reach = FOG.reach();
                if (near2 >= reach * reach) return;
                double half = Math.sqrt(reach * reach - near2);
                sFrom = Math.max(sFrom, tc - half);
                sTo = Math.min(sTo, tc + half);
                if (sTo <= sFrom) return;
            }
            fogPiece = Math.max(0.25, Math.max((FOG.end - FOG.start) / 6.0, (sTo - sFrom) / 64.0));
        }
        double s0 = sFrom;
        int cut = 0;
        while (s0 < sTo) {
            double s1 = sTo;
            while (cut < CUTS.length && CUTS[cut] <= s0) cut++;
            if (cut < CUTS.length && CUTS[cut] < sTo) s1 = CUTS[cut];
            if (s0 < fadeFrom && s1 > fadeFrom) s1 = fadeFrom;
            if (s1 - s0 > fogPiece) s1 = s0 + fogPiece;
            Vec3 p0 = a.add(dir.scale(s0)), p1 = a.add(dir.scale(s1));
            Vec3 o0 = across(dir, p0), o1 = across(dir, p1);
            if (o0 != null && o1 != null) {
                double w0 = Math.max(width(p0), halfWidth(s0, spread)), w1 = Math.max(width(p1), halfWidth(s1, spread));
                float f0 = alpha * (float) (shine(s0, spread) * tail(s0, fadeFrom, len));
                float f1 = alpha * (float) (shine(s1, spread) * tail(s1, fadeFrom, len));
                band(buf, pose, p0, p1, o0.scale(w0 * 3.0), o1.scale(w1 * 3.0), r, g, bl, f0 * 0.3f, f1 * 0.3f);
                band(buf, pose, p0, p1, o0.scale(w0), o1.scale(w1), r + (1f - r) * 0.5f, g + (1f - g) * 0.5f, bl + (1f - bl) * 0.5f, f0, f1);
            }
            s0 = s1;
        }
    }

    /** The beam's own half width {@code s} blocks from the hand: what it has at the hand and what it has spread since. */
    private static double halfWidth(double s, double spread) {
        return CORE + s * spread * 0.5;
    }

    /** How bright a spread beam still is {@code s} blocks from the hand, 1 at the hand: the light spread over its width. */
    private static double shine(double s, double spread) {
        return 1.0 / (1.0 + s * spread * 0.5 / HALF_BRIGHT);
    }

    /** 1 up to {@code fadeFrom}, then down to nothing at the beam's end. */
    private static double tail(double s, double fadeFrom, double len) {
        return s <= fadeFrom || len <= fadeFrom ? 1.0 : Math.max(0.0, (len - s) / (len - fadeFrom));
    }

    /** A band from the line out to the offsets on either side: its alpha along the line, nothing at its edges. */
    private static void band(BufferBuilder buf, Matrix4f pose, Vec3 a, Vec3 b, Vec3 oa, Vec3 ob, float r, float g, float bl,
                             float alphaA, float alphaB) {
        for (int s = -1; s <= 1; s += 2) {
            Vec3 ea = a.add(oa.scale(s)), eb = b.add(ob.scale(s));
            vertex(buf, pose, a, r, g, bl, alphaA);
            vertex(buf, pose, ea, r, g, bl, 0f);
            vertex(buf, pose, eb, r, g, bl, 0f);
            vertex(buf, pose, a, r, g, bl, alphaA);
            vertex(buf, pose, eb, r, g, bl, 0f);
            vertex(buf, pose, b, r, g, bl, alphaB);
        }
    }

    /**
     * The bright spot where the beam lands: a glow and a white-hot centre facing the camera, a touch in front of the surface,
     * at least as wide as the beam has spread to ({@code spreadRadius}).
     */
    private static void spotMark(BufferBuilder buf, Matrix4f pose, Vec3 p, Vec3 left, Vec3 up, float r, float g, float bl, float alpha,
                                 double spreadRadius) {
        double dist = p.length();
        if (dist < 0.1 || alpha <= 0f) return;
        Vec3 c = p.scale(Math.max(0.0, dist - 0.08) / dist);
        double radius = Math.max(Math.max(0.04, dist * 0.0035), spreadRadius);
        disc(buf, pose, c, left, up, radius * 3.0, r, g, bl, alpha * 0.45f);
        disc(buf, pose, c, left, up, radius, r + (1f - r) * 0.6f, g + (1f - g) * 0.6f, bl + (1f - bl) * 0.6f, alpha);
    }

    private static void disc(BufferBuilder buf, Matrix4f pose, Vec3 c, Vec3 left, Vec3 up, double radius, float r, float g, float bl, float alpha) {
        final int n = 10;
        for (int i = 0; i < n; i++) {
            double a0 = 2 * Math.PI * i / n, a1 = 2 * Math.PI * (i + 1) / n;
            Vec3 p0 = c.add(left.scale(Math.cos(a0) * radius)).add(up.scale(Math.sin(a0) * radius));
            Vec3 p1 = c.add(left.scale(Math.cos(a1) * radius)).add(up.scale(Math.sin(a1) * radius));
            vertex(buf, pose, c, r, g, bl, alpha);
            vertex(buf, pose, p0, r, g, bl, 0f);
            vertex(buf, pose, p1, r, g, bl, 0f);
        }
    }

    /** The unit vector across the beam at a camera-relative point, as seen from the camera; null looking straight along it. */
    private static Vec3 across(Vec3 dir, Vec3 p) {
        Vec3 s = dir.cross(p);
        double l = s.length();
        return l < 1.0e-6 ? null : s.scale(1.0 / l);
    }

    /**
     * The beam's half width at a camera-relative point: about the same few pixels wherever it is (an angle, not a size), a
     * touch more up close so the hand's end has some body; a fixed size flared into a cone at the hand.
     */
    private static double width(Vec3 p) {
        return 0.0015 + p.length() * 0.0011;
    }

    private static void vertex(BufferBuilder buf, Matrix4f pose, Vec3 p, float r, float g, float b, float a) {
        if (FOG.on && a > 0f) a *= FOG.clear(p.x, p.y, p.z);
        buf.vertex(pose, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).endVertex();
    }

    /**
     * The frame's fog for the beams (0.12.4). The beam is drawn with the plain position-colour shader, which has no fog, so a
     * laser showed over a weather's fog (More Weathers' heavy fog, through Camafy's weather fog) at full strength. Vanilla's
     * terrain fog is taken as it stands at the beam's pass ({@code RenderSystem}'s start, end, shape and colour) and each
     * vertex's light is scaled by what the fog leaves of it, vanilla's own curve (a smoothstep from the start to the end,
     * spherical or cylindrical): the beam's light is added to what is behind it, so where the blocks fade to the fog colour it
     * fades to nothing. A fog pushed out of the way (Distant Horizons' "vanilla fog off", start past 1e12) is no fog.
     * {@code -Dlivelylighting.laserFog=false} draws the beams without it, as before.
     */
    private static final class Fog {
        boolean on, cylinder;
        float start, end, strength;

        void take() {
            on = false;
            if ("false".equalsIgnoreCase(System.getProperty("livelylighting.laserFog"))) return;
            start = RenderSystem.getShaderFogStart();
            end = RenderSystem.getShaderFogEnd();
            float[] colour = RenderSystem.getShaderFogColor();
            strength = colour != null && colour.length > 3 ? Math.max(0f, Math.min(1f, colour[3])) : 1f;
            if (!(end > 0f) || end > 1.0e12f || !(start < end) || strength <= 0f) return;
            cylinder = RenderSystem.getShaderFogShape() == com.mojang.blaze3d.shaders.FogShape.CYLINDER;
            on = true;
        }

        /** How far from the camera the fog hides everything, along any line (a cylinder's corner reaches further). */
        double reach() {
            return cylinder ? end * 1.415 : end;
        }

        /** The share of a camera-relative point's light the fog leaves: 1 before its start, 0 past its end. */
        float clear(double x, double y, double z) {
            double d = cylinder ? Math.max(Math.sqrt(x * x + z * z), Math.abs(y)) : Math.sqrt(x * x + y * y + z * z);
            if (d <= start) return 1f;
            if (d >= end) return 1f - strength;
            double t = (d - start) / (end - start);
            return 1f - strength * (float) (t * t * (3.0 - 2.0 * t));
        }
    }

    /** The frame's fog (the render thread only). */
    private static final Fog FOG = new Fog();
}
