package net.cama.livelylighting.client.dynamic;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.source.BlockLightDefs;
import net.cama.livelylighting.source.Falloff;
import net.cama.livelylighting.source.LightShape;
import net.cama.livelylighting.source.ShipLampScale;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The lamps of Valkyrien Skies ships as dynamic lights on the client: every luminous block of a loaded ship, capped per ship
 * ({@code max_lamps_per_ship}: the brightest, then the nearest the camera) and over all ships
 * ({@code client.lightmap_max_moving_lamps}), each moving with its ship's render pose. A lamp with a block definition (or in
 * {@code #livelylighting:headlights}) is a spot light along its facing: a headlight. Needs {@code vs_support}; light blocks
 * count as lamps only with {@code light_blocks_are_lamps}.
 *
 * <p>When a ship is looked at (0.11.3): when it is first seen, when one of its chunks comes to this client or a block that
 * gives light changes on it (the client level tells {@link ClientLightEngine}), and every 60 ticks besides. A ship looked at
 * for an event between ticks has its lamps given before the next frame ({@link #refreshMarked}), the lights of no other ship
 * touched. Until 0.11.2 a ship was looked at when first seen and then every 60 ticks alone: Valkyrien Skies can tell the
 * client of a new ship before its chunk comes, so the first look found nothing, and a block of glowstone turned into a ship
 * left the ground dark for up to three seconds; a lamp placed on a ship waited as long.
 *
 * <p>A lamp of the world that goes to a ship (0.11.3): the client hears the world's block go while the ship that took it is
 * just there. Until the ship's chunk holding it comes, the lamp is drawn on the ship where it will be
 * ({@link #departed}), at its level, in its colour and under the key it will have, so the world's light going leaves no dark
 * frame and the lamp's own light takes over without a step. Lamps that come with their ship, or that an event found, show at
 * once rather than wait for their slab ({@link #drawnAtOnce}). {@code -Dlivelylighting.shipLampEvents=false} is the way
 * before.
 *
 * <p>A lamp of the world that goes before its ship is known (0.11.5): Valkyrien Skies gives the client world a new ship only
 * at the client's next tick (its client ship world runs the ship packets it got at its tick), while a block change is applied
 * at the next frame. VS's ship creator (the item that turns the block it is used on into a ship) moves the block as an
 * ordinary change, so the world's block could go up to a tick before the client knew the ship that took it: no ship stood
 * there, nothing was drawn, and the ground went dark until that tick. Such a lamp gone to air is now drawn where it was
 * ({@link #bridged}) until the ship that took it is known (then it goes on as a lamp drawn ahead of its chunk, or the ship's
 * own lamp, under the key the ship lamp has) or a short while passes: {@link #BRIDGE_NANOS}, longer when a ship chunk came
 * for a ship the client doesn't know yet (VS holds those until it knows the ship: a ship is on its way).
 * {@code -Dlivelylighting.shipLampBridgeMs=0} draws nothing for it, as before.
 *
 * <p>Where nothing takes the ship's own blocks into account (the lightmap renderer, or transmission off), a point lamp
 * shines in the colour its light leaves the ship's blocks with (0.6.4): Colorful Lighting's stored light round the lamp in
 * the shipyard, so glowstone boxed in red glass lights the ground red, as it does through the shaders' block volume. Asked
 * again every {@link #HUE_TICKS} ticks, a lamp at a time.
 */
final class ShipLamps {
    /** A ship's lamps are looked for again this often at the latest; its chunks and lamp blocks arriving ask at once. */
    private static final int RESCAN_TICKS = 60;
    /** Lamps found this soon after their ship was first seen came with it (0.11.3): drawn at once. */
    static final int ARRIVAL_TICKS = 20;
    /** The longest a lamp the world gave a ship is drawn before the ship's chunk holding it comes (0.11.3). */
    private static final int EXPECT_TICKS = 20;
    /** The most changed blocks noted per ship between two looks; past it the ship's bounds alone are walked. */
    private static final int MAX_CHANGED = 64;
    /** Switch (0.11.3): {@code -Dlivelylighting.shipLampEvents=false} looks at ships when first seen and every 60 ticks alone. */
    static final boolean EVENTS = !"false".equalsIgnoreCase(System.getProperty("livelylighting.shipLampEvents", "true"));
    /**
     * Switch (0.11.5): {@code -Dlivelylighting.shipLampBridgeMs=<ms>} is how long a lamp of the world gone to air where no
     * ship is known is drawn where it was, waiting for a ship to take it (75 by default; 0 for not at all). A broken lamp
     * with no ship stays lit this long at most, about as long as the world's own light takes to leave the section's mesh.
     */
    static final long BRIDGE_NANOS = Math.max(0L, Long.getLong("livelylighting.shipLampBridgeMs", 75L)) * 1_000_000L;
    /** How long the wait lasts when a ship chunk came for a ship not known yet, from a second before the lamp went on. */
    private static final long BRIDGE_COMING_NANOS = 400_000_000L;
    private static final long COMING_BEFORE_NANOS = 1_000_000_000L;
    private static final int MAX_BRIDGED = 16;
    /** The id the bridged lamps' lights are given under, as if they were a ship's (no VS ship has a negative id). */
    private static final long BRIDGE_ID = Long.MIN_VALUE + 0x5B;

    private static final int HUE_TICKS = 20;

    private static final class Lamp {
        final BlockPos pos;
        final BlockState state;
        final int emission;
        /** What the block takes away instead (0.9.0): 0xRRGGBB, or 0 for a lamp that gives light. */
        final int absorb;
        /** The colour the lamp's light leaves the ship with, -1 unknown; asked at {@link #hueTick}. */
        int hue = -1;
        /** Far enough back that a new lamp is asked at once (not Long.MIN_VALUE: the tick minus it overflows). */
        long hueTick = -1_000_000L;

        Lamp(BlockPos pos, BlockState state, int emission, int absorb) {
            this.pos = pos;
            this.state = state;
            this.emission = emission;
            this.absorb = absorb;
        }
    }

    /** A ship's lamps as last looked for, when that was, and when the ship was first seen. */
    private record Scan(long tick, long firstSeen, List<Lamp> lamps) {}

    /** A lamp the world gave a ship whose chunk holding it hasn't come: drawn from where it will be until {@code until}. */
    private record Expected(BlockPos pos, BlockState state, int level, long until) {}

    /** A lamp of the world gone to air where no ship was known (0.11.5): drawn where it was from {@code since} (nano time). */
    private record Bridged(BlockPos pos, BlockState state, int level, long since) {}

    private final List<Bridged> bridged = new ArrayList<>(2);
    /** When a ship chunk last came for a ship this client didn't know (nano time), 0 for never. */
    private long shipComingAt;
    /** {bridges begun, handed to their ship, given up}, for tests. */
    private final long[] bridgeStats = new long[3];

    private final Map<Long, Scan> scans = new HashMap<>();
    /** Ships to look at again before the next frame: a chunk of theirs came, or a block that gives light changed on them. */
    private final LongOpenHashSet marked = new LongOpenHashSet();
    /** The blocks that changed on the marked ships, by ship: read even where the ship's bounds don't hold them yet. */
    private final Long2ObjectOpenHashMap<LongArrayList> changed = new Long2ObjectOpenHashMap<>();
    /** The lamps the world just gave ships, by ship. */
    private final Long2ObjectOpenHashMap<List<Expected>> expected = new Long2ObjectOpenHashMap<>();
    /** The keys of the lights each ship gave last, so a ship looked at between ticks replaces its own and nothing else. */
    private final Long2ObjectOpenHashMap<long[]> given = new Long2ObjectOpenHashMap<>();
    /** The keys of the lamps to be drawn at once this tick: lamps that came with their ship or that an event found. */
    private final LongOpenHashSet atOnce = new LongOpenHashSet();
    /**
     * Ship chunks that came before this client knew their ship, by packed chunk position, with the tick they came: asked
     * again at each tick and at each look an event asks for, until the ship is known (then it is marked) or
     * {@link #ARRIVAL_TICKS} have passed. They ask for no look of their own: nothing is done for them before a frame.
     */
    private final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap orphans = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();

    void forget() {
        scans.clear();
        marked.clear();
        changed.clear();
        expected.clear();
        given.clear();
        atOnce.clear();
        orphans.clear();
        bridged.clear();
        shipComingAt = 0;
    }

    /** For tests: {bridges begun, handed to their ship, given up} (0.11.5). */
    long[] bridgeStats() {
        return bridgeStats.clone();
    }

    /** How many lamps of the world are drawn where they were, waiting for their ship (for tests). */
    int bridgedCount() {
        return bridged.size();
    }

    /** Whether a ship was found to carry lamps at its last scan. */
    boolean hasLamps(long shipId) {
        Scan scan = scans.get(shipId);
        return scan != null && !scan.lamps.isEmpty();
    }

    /** Whether an event since the last look named a ship, or a lamp drawn where it was has waited its time out (per frame: no look-up). */
    boolean pending() {
        if (!marked.isEmpty()) return true;
        if (bridged.isEmpty()) return false;
        long t = System.nanoTime();
        for (Bridged b : bridged) if (t - b.since > lifetime(b)) return true;
        return false;
    }

    /** How long a lamp of the world gone where no ship was known is drawn where it was. */
    private long lifetime(Bridged b) {
        return shipComingAt != 0 && shipComingAt - b.since > -COMING_BEFORE_NANOS ? Math.max(BRIDGE_NANOS, BRIDGE_COMING_NANOS) : BRIDGE_NANOS;
    }

    /**
     * A chunk packet came to this client, before Valkyrien Skies decides whether to hold it (0.11.5, the packet listener's
     * {@code handleLevelChunkWithLight}, render thread): a ship chunk whose ship the client doesn't know yet means a ship is on
     * its way, and a lamp of the world drawn where it was waits for it longer.
     */
    void chunkPacket(ClientLevel level, int chunkX, int chunkZ) {
        if (!Ships.chunkInShipyard(level, chunkX, chunkZ)) return;
        if (Ships.managing(level, (chunkX << 4) + 8, 0, (chunkZ << 4) + 8) == null) shipComingAt = System.nanoTime();
    }

    /** Whether a ship's lamp is to be drawn at once rather than wait for its slab (it came with its ship, or an event found it). */
    boolean drawnAtOnce(long key) {
        return !atOnce.isEmpty() && atOnce.contains(key);
    }

    /** A chunk came to this client: if it is a ship's (true), that ship is looked at again before the next frame. Render thread. */
    boolean chunkArrived(ClientLevel level, int chunkX, int chunkZ) {
        if (!Ships.chunkInShipyard(level, chunkX, chunkZ)) return false;
        ShipRef ship = Ships.managing(level, (chunkX << 4) + 8, 0, (chunkZ << 4) + 8);
        if (ship != null) marked.add(ship.id());
        // no ship known for it yet: asked again at the next look
        else if (orphans.size() < MAX_CHANGED) orphans.put(net.minecraft.world.level.ChunkPos.asLong(chunkX, chunkZ), level.getGameTime());
        return true;
    }

    /** The ship chunks that came before their ship: those whose ship is known now mark it; the old ones are forgotten. */
    private void adoptOrphans(ClientLevel level) {
        if (orphans.isEmpty()) return;
        long now = level.getGameTime();
        var it = orphans.long2LongEntrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            long chunk = e.getLongKey();
            int x = net.minecraft.world.level.ChunkPos.getX(chunk), z = net.minecraft.world.level.ChunkPos.getZ(chunk);
            ShipRef ship = Ships.managing(level, (x << 4) + 8, 0, (z << 4) + 8);
            if (ship != null) {
                marked.add(ship.id());
                it.remove();
            } else if (now - e.getLongValue() > ARRIVAL_TICKS) {
                it.remove();
            }
        }
    }

    /**
     * A block that gives light, before or after, changed at {@code pos}. True when the place is in a shipyard: its ship is then
     * looked at again before the next frame. Render thread.
     */
    boolean lampChanged(ClientLevel level, BlockPos pos) {
        if (!Ships.inShipyard(level, pos)) return false;
        ShipRef ship = Ships.managing(level, pos);
        if (ship == null) return true;
        marked.add(ship.id());
        LongArrayList at = changed.get(ship.id());
        if (at == null) changed.put(ship.id(), at = new LongArrayList(2));
        if (at.size() < MAX_CHANGED) at.add(pos.asLong());
        return true;
    }

    /**
     * A block of the world that gave light is gone (its new state gives less). When a ship seen for no more than
     * {@link #ARRIVAL_TICKS} stands where it was, the block went to that ship: until the ship's chunk holding it comes, the
     * lamp is drawn on the ship where it will be. True when it is. Render thread.
     */
    boolean departed(ClientLevel level, BlockPos pos, BlockState state, BlockState now, LivelyConfig config) {
        if (state.is(Blocks.LIGHT) && !config.light_blocks_are_lamps) return false;
        if (LightColors.absorbOf(state) != 0) return false;
        int lampLevel = LightColors.levelOf(state);
        if (lampLevel <= 0) return false;
        int took = toShip(level, pos, state, lampLevel);
        if (took != NO_SHIP) return took == AHEAD;
        // no ship known there (0.11.5): the ship that took it may not be given to the client world yet
        if (BRIDGE_NANOS > 0 && now.isAir() && bridged.size() < MAX_BRIDGED) {
            bridged.add(new Bridged(pos.immutable(), state, lampLevel, System.nanoTime()));
            marked.add(BRIDGE_ID);
            bridgeStats[0]++;
        }
        return false;
    }

    private static final int NO_SHIP = 0, AHEAD = 1, OWN = 2;

    /**
     * The ship seen for no more than {@link #ARRIVAL_TICKS} that stands where a lamp of the world was: {@link #AHEAD} when the
     * lamp is now drawn on it ahead of its chunk, {@link #OWN} when it is drawn already (or can't be), {@link #NO_SHIP}.
     */
    private int toShip(ClientLevel level, BlockPos pos, BlockState state, int lampLevel) {
        long now = level.getGameTime();
        Vec3 centre = Vec3.atCenterOf(pos);
        for (ShipRef ship : Ships.intersecting(level, new AABB(pos).deflate(0.25))) {
            Scan scan = scans.get(ship.id());
            // a ship that stood there before is no ship this block went to
            if (scan != null && now - scan.firstSeen > ARRIVAL_TICKS) continue;
            Vec3 at = ship.toShip(centre);
            if (at == null) continue;
            BlockPos shipPos = BlockPos.containing(at);
            if (scan != null && near(scan.lamps, shipPos)) return OWN; // its own lamp is drawn already
            // its chunk is here: the look the ship is marked for finds the lamp itself
            if (level.getChunkSource().getChunkNow(shipPos.getX() >> 4, shipPos.getZ() >> 4) != null) {
                marked.add(ship.id());
                return OWN;
            }
            List<Expected> list = expected.get(ship.id());
            if (list == null) expected.put(ship.id(), list = new ArrayList<>(2));
            if (list.size() >= MAX_CHANGED) return OWN;
            list.add(new Expected(shipPos, state, lampLevel, now + EXPECT_TICKS));
            marked.add(ship.id());
            return AHEAD;
        }
        return NO_SHIP;
    }

    /**
     * The lamps of the world drawn where they were: one a ship now known stands on goes to that ship (in the same look, so
     * the light changes hands on one frame); one that has waited its time out is given up.
     */
    private void adoptBridged(ClientLevel level) {
        if (bridged.isEmpty()) return;
        long t = System.nanoTime();
        var it = bridged.iterator();
        while (it.hasNext()) {
            Bridged b = it.next();
            if (toShip(level, b.pos, b.state, b.level) != NO_SHIP) {
                it.remove();
                marked.add(BRIDGE_ID);
                bridgeStats[1]++;
            } else if (t - b.since > lifetime(b)) {
                it.remove();
                marked.add(BRIDGE_ID);
                bridgeStats[2]++;
            }
        }
    }

    /** The lights of the lamps drawn where they were, into {@code out}, shown at once. */
    private void bridgeLights(Falloff falloff, List<DynamicLight> out) {
        for (Bridged b : bridged) {
            Vec3 centre = Vec3.atCenterOf(b.pos);
            BlockLightDefs.BlockLightData def = BlockLightDefs.get(b.state.getBlock());
            int rgb = def != null && def.color() >= 0 ? def.color() : LightColors.ofBlock(b.state);
            long key = 0x5B00000000000000L | (mix(b.pos.asLong()) & 0x00FFFFFFFFFFFFFFL);
            DynamicLight light = new DynamicLight(key, DynamicLight.Kind.SHIP_LAMP, pt -> centre, null, b.level, rgb, LightShape.POINT, 0f, b.level, falloff);
            atOnce.add(key);
            out.add(light);
        }
    }

    /** The ships' lamps this tick, as lights; nearest the camera first across ships, under the caps. */
    void collect(ClientLevel level, Vec3 camera, LivelyConfig config, Falloff falloff, List<DynamicLight> out) {
        atOnce.clear();
        if (!config.vs_support || !Ships.available()) {
            forget();
            return;
        }
        adoptOrphans(level);
        adoptBridged(level);
        long now = level.getGameTime();
        // the shaders' block volume holds the ship's blocks and tints the lamp itself; elsewhere the lamp carries the tint
        boolean ownHue = !ClientLights.slabsTintLamps();
        List<DynamicLight> found = new ArrayList<>();
        given.clear();
        Ships.forEachLoaded(level, ship -> {
            if (!ship.isLoaded()) return;
            int from = found.size();
            lightsOf(level, ship, camera, config, falloff, ownHue, now, found);
            if (found.size() > from) given.put(ship.id(), keys(found, from));
        });
        if (!bridged.isEmpty()) {
            int from = found.size();
            bridgeLights(falloff, found);
            given.put(BRIDGE_ID, keys(found, from));
        }
        marked.clear();
        changed.clear();
        List<DynamicLight> lamps = found;
        scans.keySet().removeIf(id -> {
            ShipRef ref = Ships.byId(level, id);
            return ref == null || !ref.exists();
        });
        if (!expected.isEmpty()) expected.keySet().removeIf(id -> !scans.containsKey(id));
        int cap = Math.max(0, config.client.lightmap_max_moving_lamps);
        if (cap > 0 && lamps.size() > cap) {
            lamps.sort((a, b) -> Double.compare(a.pos.distanceToSqr(camera), b.pos.distanceToSqr(camera)));
            lamps = lamps.subList(0, cap);
        }
        out.addAll(lamps);
    }

    /**
     * The ships an event named since the last look, looked at now and their lights given into {@code out} (0.11.3, between
     * ticks, before a frame). Returns the keys those ships gave before, which their new lights replace; every light given
     * here is to be drawn at once.
     */
    long[] refreshMarked(ClientLevel level, Vec3 camera, LivelyConfig config, Falloff falloff, List<DynamicLight> out) {
        adoptOrphans(level);
        adoptBridged(level);
        if (marked.isEmpty()) return new long[0];
        long now = level.getGameTime();
        boolean ownHue = !ClientLights.slabsTintLamps();
        LongArrayList replaced = new LongArrayList();
        for (long id : marked.toLongArray()) {
            long[] was = given.remove(id);
            if (was != null) replaced.addElements(replaced.size(), was);
            if (id == BRIDGE_ID) {
                int from = out.size();
                bridgeLights(falloff, out);
                if (out.size() > from) given.put(id, keys(out, from));
                continue;
            }
            ShipRef ship = Ships.byId(level, id);
            if (ship == null || !ship.isLoaded()) continue;
            int from = out.size();
            lightsOf(level, ship, camera, config, falloff, ownHue, now, out);
            if (out.size() > from) given.put(id, keys(out, from));
        }
        marked.clear();
        changed.clear();
        return replaced.toLongArray();
    }

    /** Forgets what the events named (the client stopped drawing between them). */
    void dropMarks() {
        marked.clear();
        changed.clear();
        orphans.clear();
        bridged.clear();
    }

    /** One ship's lamps as lights into {@code out}: looked for again when due, named by an event or new, and its expected lamps. */
    private void lightsOf(ClientLevel level, ShipRef ship, Vec3 camera, LivelyConfig config, Falloff falloff, boolean ownHue, long now, List<DynamicLight> out) {
        long id = ship.id();
        Scan scan = scans.get(id);
        boolean asked = EVENTS && marked.contains(id);
        if (scan == null || asked || now - scan.tick >= RESCAN_TICKS) {
            Scan old = scan;
            scan = new Scan(now, old == null ? now : old.firstSeen, scan(level, ship, config, asked ? changed.get(id) : null));
            if (old != null) keepHues(old.lamps, scan.lamps);
            scans.put(id, scan);
            // a lamp put on or taken off a ship in view: the block volume takes its block at once instead of within ten ticks
            if (asked && old != null && old.lamps.size() != scan.lamps.size()) ColorfulBridge.blocksMoved();
        }
        boolean shownAtOnce = asked || EVENTS && now - scan.firstSeen <= ARRIVAL_TICKS;
        List<Lamp> kept = cap(ship, scan.lamps, camera, config.max_lamps_per_ship);
        // a ship drawn at another size: its lamps reach as far as it is scaled (0.6.8)
        double scale = ShipLampScale.of(ship, config);
        float maxReach = Math.max(15, Math.min(48, config.client.scaled_lamp_max_reach));
        for (Lamp lamp : kept) {
            if (ownHue && lamp.absorb == 0 && now - lamp.hueTick >= HUE_TICKS) {
                lamp.hueTick = now + (lamp.pos.hashCode() & 7);
                lamp.hue = LightColors.ofLamp(level, lamp.pos);
            }
            DynamicLight light = toLight(ship, lamp, falloff, ownHue, scale, maxReach);
            if (shownAtOnce) atOnce.add(light.ownerKey);
            out.add(light);
        }
        // the lamps the world gave this ship whose chunk hasn't come yet, drawn from where they will be
        List<Expected> waiting = expected.get(id);
        if (waiting == null) return;
        final List<Lamp> have = scan.lamps;
        waiting.removeIf(e -> now >= e.until || near(have, e.pos) || level.getChunkSource().getChunkNow(e.pos.getX() >> 4, e.pos.getZ() >> 4) != null);
        if (waiting.isEmpty()) {
            expected.remove(id);
            return;
        }
        for (Expected e : waiting) {
            DynamicLight light = toLight(ship, new Lamp(e.pos, e.state, e.level, 0), falloff, false, scale, maxReach);
            atOnce.add(light.ownerKey);
            out.add(light);
        }
    }

    /** How many lamps the world gave ships are drawn ahead of their chunks now (for tests). */
    int expectedCount() {
        int n = 0;
        for (List<Expected> list : expected.values()) n += list.size();
        return n;
    }

    private static long[] keys(List<DynamicLight> lights, int from) {
        long[] keys = new long[lights.size() - from];
        for (int i = from; i < lights.size(); i++) keys[i - from] = lights.get(i).ownerKey;
        return keys;
    }

    /** Whether a lamp lies within a block and a half of a shipyard position. */
    private static boolean near(List<Lamp> lamps, BlockPos pos) {
        for (Lamp lamp : lamps) if (lamp.pos.distSqr(pos) <= 2.25) return true;
        return false;
    }

    /** A lamp found again by a new scan keeps the hue it was given, and its turn to be asked. */
    private static void keepHues(List<Lamp> old, List<Lamp> fresh) {
        if (old.isEmpty() || fresh.isEmpty()) return;
        Map<BlockPos, Lamp> byPos = new HashMap<>();
        for (Lamp lamp : old) byPos.put(lamp.pos, lamp);
        for (Lamp lamp : fresh) {
            Lamp was = byPos.get(lamp.pos);
            if (was == null || was.state != lamp.state) continue;
            lamp.hue = was.hue;
            lamp.hueTick = was.hueTick;
        }
    }

    /**
     * Every lamp of the ship. {@code extra}: blocks that changed on it since the last look, read where the ship's bounds don't
     * hold them yet (the client may hear of a block before of the ship's grown bounds).
     */
    private static List<Lamp> scan(ClientLevel level, ShipRef ship, LivelyConfig config, @Nullable LongArrayList extra) {
        List<Lamp> lamps = new ArrayList<>();
        // what each block state is, asked once a scan: {the level it gives light at, what it takes away}. The level is
        // Colorful Lighting's for the block (0.9.0): an end gateway gives light for the game and none for Colorful Lighting,
        // which makes it take light away instead, and so it does here
        Map<BlockState, int[]> known = new java.util.IdentityHashMap<>();
        java.util.function.Function<BlockState, int[]> what = state -> known.computeIfAbsent(state, s -> {
            int absorb = LightColors.absorbOf(s);
            return new int[]{absorb != 0 ? 0 : LightColors.levelOf(s), absorb};
        });
        ship.forEachBlock(state -> {
            int[] is = what.apply(state);
            return is[0] > 0 || is[1] != 0;
        }, (pos, state) -> add(lamps, pos.immutable(), state, what.apply(state), config));
        if (extra != null && !extra.isEmpty()) {
            BoundingBox bounds = ship.shipyardBlocks();
            for (int i = 0; i < extra.size(); i++) {
                BlockPos pos = BlockPos.of(extra.getLong(i));
                if (bounds != null && bounds.isInside(pos)) continue; // the walk above read it
                LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk == null) continue;
                BlockState state = chunk.getBlockState(pos);
                int[] is = what.apply(state);
                if (is[0] <= 0 && is[1] == 0) continue;
                boolean twice = false;
                for (Lamp lamp : lamps) if (lamp.pos.equals(pos)) twice = true;
                if (!twice) add(lamps, pos, state, is, config);
            }
        }
        return lamps;
    }

    private static void add(List<Lamp> lamps, BlockPos pos, BlockState state, int[] is, LivelyConfig config) {
        if (state.is(Blocks.LIGHT) && !config.light_blocks_are_lamps) return;
        if (is[1] != 0) lamps.add(new Lamp(pos, state, is[1] >>> 24, is[1] & 0xFFFFFF));
        else if (is[0] > 0) lamps.add(new Lamp(pos, state, is[0], 0));
    }

    private static List<Lamp> cap(ShipRef ship, List<Lamp> lamps, Vec3 camera, int cap) {
        if (cap <= 0 || lamps.size() <= cap) return lamps;
        List<Lamp> ranked = new ArrayList<>(lamps);
        ranked.sort((a, b) -> {
            if (a.emission != b.emission) return Integer.compare(b.emission, a.emission);
            Vec3 wa = ship.toWorld(Vec3.atCenterOf(a.pos)), wb = ship.toWorld(Vec3.atCenterOf(b.pos));
            double da = wa == null ? Double.MAX_VALUE : wa.distanceToSqr(camera), db = wb == null ? Double.MAX_VALUE : wb.distanceToSqr(camera);
            return Double.compare(da, db);
        });
        return ranked.subList(0, cap);
    }

    /**
     * Switch (0.11.4): {@code -Dlivelylighting.uniqueLampKeys=false} gives ships' and contraptions' lamps their keys as before,
     * from the low 24 bits of the block's packed place alone.
     */
    static final boolean UNIQUE_KEYS = !"false".equalsIgnoreCase(System.getProperty("livelylighting.uniqueLampKeys", "true"));

    /**
     * The key of a ship's lamp light: the same for a lamp drawn ahead of its chunk as for the lamp found there. Since 0.11.4 it
     * is made from every bit of the ship and of the place: it took the low 24 bits of the packed place alone, which are the
     * place's height and part of its z, so two lamps of a ship that differed only along x shared a key. Colorful Lighting
     * keeps one slab a key and took the pair for one light jumping between them, rebuilding that slab on every tick (with six
     * ships of four lamps, 230 slabs a second and a worker core all but full), and the fades and holds of the pair were one.
     */
    static long key(long shipId, BlockPos pos) {
        if (!UNIQUE_KEYS) return (shipId << 24) ^ (pos.asLong() & 0xFFFFFFL) ^ 0x5A00000000000000L;
        return 0x5A00000000000000L | (mix(shipId * 0x9E3779B97F4A7C15L + pos.asLong()) & 0x00FFFFFFFFFFFFFFL);
    }

    /** Murmur3's finaliser: every input bit reaches every output bit. */
    static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    private static DynamicLight toLight(ShipRef ship, Lamp lamp, Falloff falloff, boolean ownHue, double scale, float maxReach) {
        DynamicLight light = lightOf(ship, lamp, falloff, ownHue, scale, maxReach);
        // a ship at its own size: Colorful Lighting searches the lamp's way in the ship's own grid (0.11.4)
        if (Math.abs(ship.scale() - 1.0) < 0.01) light.onShip(ship, Vec3.atCenterOf(lamp.pos));
        return light;
    }

    private static DynamicLight lightOf(ShipRef ship, Lamp lamp, Falloff falloff, boolean ownHue, double scale, float maxReach) {
        Vec3 centre = Vec3.atCenterOf(lamp.pos);
        final BlockPos at = lamp.pos;
        final long shipId = ship.id();
        DynamicLight.Mover mover = pt -> {
            Vec3 w = ship.toWorld(centre, pt >= 1.0f ? ShipRef.Pose.TICK : ShipRef.Pose.RENDER);
            if (w == null) return centre;
            // at the tick, where its way through the blocks is worked out: in the cell its block was written to (0.12.1)
            return pt >= 1.0f ? ShipBlocks.intoCell(shipId, at, w) : w;
        };
        BlockLightDefs.BlockLightData def = BlockLightDefs.get(lamp.state.getBlock());
        long key = key(ship.id(), lamp.pos);
        if (lamp.absorb != 0) {
            // a block that takes light away (0.9.0): a light that absorbs, a level lost a block as its darkness is in the world
            float stretch = ShipLampScale.stretch(lamp.emission, scale, maxReach);
            return new DynamicLight(key, DynamicLight.Kind.SHIP_LAMP, mover, null, lamp.emission, net.cama.livelylighting.dynamiclighting.engine.LightData.ABSORB | lamp.absorb,
                    LightShape.POINT, 0f, lamp.emission * stretch, Falloff.DIAMOND, -1, 0f, null, stretch);
        }
        if (def != null && def.shape() == LightShape.SPOT && def.isLit(lamp.state)) {
            Direction facing = def.directionOf(lamp.state);
            if (facing != null) {
                Vec3 local = new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());
                DynamicLight.Mover dir = pt -> {
                    Vec3 d = ship.dirToWorld(local);
                    return d == null ? local : d;
                };
                float range = ShipLampScale.spotRange(def.range() > 0 ? def.range() : LightShape.DEFAULT_SPOT_RANGE, scale);
                return new DynamicLight(key, DynamicLight.Kind.SHIP_LAMP, mover, dir, def.levelOf(lamp.state), def.color() >= 0 ? def.color() : LightColors.ofBlock(lamp.state), LightShape.SPOT,
                        def.coneDegrees() > 0 ? def.coneDegrees() : LightShape.DEFAULT_CONE_DEGREES, range, falloff);
            }
        }
        int level = def != null ? def.levelOf(lamp.state) : lamp.emission;
        // a lamp without a colour of its own takes the colour Colorful Lighting gives its block (a sea lantern's blue)
        // a blacklight stays one (0.7.1): the light stored round it is only the violet that shows of it
        int own = def != null && def.color() >= 0 ? def.color() : LightColors.ofBlock(lamp.state);
        int rgb = def != null && def.color() >= 0 || own == net.cama.livelylighting.dynamiclighting.engine.LightData.BLACKLIGHT ? own
                : ownHue && lamp.hue >= 0 ? lamp.hue : own;
        float stretch = ShipLampScale.stretch(level, scale, maxReach);
        return new DynamicLight(key, DynamicLight.Kind.SHIP_LAMP, mover, null, level, rgb, LightShape.POINT, 0f, level * stretch, falloff, -1, 0f, null, stretch);
    }
}
