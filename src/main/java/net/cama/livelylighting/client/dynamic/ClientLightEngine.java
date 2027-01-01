package net.cama.livelylighting.client.dynamic;

import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.compat.CuriosLights;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.cama.livelylighting.source.Falloff;
import net.cama.livelylighting.source.LightShape;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.cama.livelylighting.headlight.Headlights;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The client's light sources this tick: every entity the client knows that gives light by the shared rules
 * ({@link LightCalculator}: hands, armour, curios, carried block, burning, glowing, creepers, TNT, definitions, tags), the
 * forced levels and switched-off entities the server told us, the lamps of ships ({@link ShipLamps}) and contraptions, and
 * other mods' lights. Levels fade in and out as the server module's do ({@code smoothing}, {@code fade_in_rate},
 * {@code trail_decay_rate}, players and other mods' lights, every entity with {@code smoothing_all_entities}); a light's
 * reach follows its faded level (0.6.0: it took the wanted level, so a torch put away vanished at once instead of fading).
 * Point lights near each other add a merged light over them ({@link ClientClusters}, 0.6.3).
 * A light without a colour of its own takes the colour Colorful Lighting gives its source ({@link LightColors}). Positions
 * are continuous: an entity's light sits at its eye, a lamp at its block centre, and each light knows where it is at any
 * moment of the frame. Run once per client tick on the render thread; the result is an immutable list the renderers read.
 */
public final class ClientLightEngine {
    private static final int MAX_SLOTS = 8;

    /** A source's fade state: the level it has reached, and the tick it was last wanted. */
    private static final class Fade {
        float established;
        float held;
        long lastSeen;
        /** What the light was while it was wanted: one fading out keeps its shape, cone and range. */
        @Nullable LightShape shape;
        float cone;
        float range;
    }

    private final Map<Long, Fade> fades = new HashMap<>();
    private final ShipLamps shipLamps = new ShipLamps();
    private final ContraptionLamps contraptionLamps = new ContraptionLamps();
    private final ShipFires shipFires = new ShipFires();
    private final WorldLamps worldLamps = new WorldLamps();
    private final ClientClusters clusters = new ClientClusters();

    /** A light held dark while Colorful Lighting builds the slab that says where its light may go, then let up. */
    private static final class Hold {
        int age;
        /** The share of its level the light shows (1 once let up). */
        float shown;
        boolean ready;
        long lastSeen;
    }

    private final Map<Long, Hold> holds = new HashMap<>();
    /** The longest a new light waits for its slab: a light beyond the slabs never gets one. */
    private static final int HOLD_TICKS = 6;
    /** The share of its level a held light gains a tick once it is let up. */
    private static final float REVEAL_STEP = 0.5f;
    /** The API lights at the moment of the frame being drawn, by key (filled once per frame for the renderers). */
    private final Map<Long, net.camacraft.camafy.light.LightSource> apiFrame = new HashMap<>();
    /** The API lights as last given, by key, so one that stops being given fades out where it was. */
    private final Map<Long, net.camacraft.camafy.light.LightSource> apiLast = new HashMap<>();
    private float apiFramePartialTick = Float.NaN;
    private long apiFrameTick = -1;
    private static final long API_KEY_BIT = 0x4000000000000000L;
    private volatile List<DynamicLight> lights = Collections.emptyList();
    private long tick;
    /** This engine's own ticks (the game's time stands still under a frozen tick rate while heads still turn). */
    private long ticks;

    /**
     * Where a beam's carrier looked at this engine's last two ticks (0.11.2): a carried spot light is aimed between them
     * through the frame. The entity's own previous head turn can't be used for that: Entity Culling's tick culling
     * (on in the pack) runs only a part of the client tick of an entity out of view, which moves the head but never
     * sets its previous turn, so the beam of another player behind the camera swung from where they looked when they
     * left the view to where they look now in every tick, and the light flickered over whatever it lit.
     */
    private static final class Look {
        /** The look at the tick before and at this tick, as the game gives it whole (a gravity mod's turn included). */
        Vec3 v0, v1;
        /** The look lagged half way a tick behind (0.12.1, a hand's sway, {@link HandAim}), the tick before and this tick. */
        Vec3 lag0, lag1;
        long seen;
    }

    private final Map<Integer, Look> looks = new HashMap<>();

    public List<DynamicLight> lights() {
        return lights;
    }

    public void forget() {
        fades.clear();
        looks.clear();
        apiLast.clear();
        shipLamps.forget();
        contraptionLamps.forget();
        shipFires.forget();
        worldLamps.forget();
        clusters.forget();
        holds.clear();
        ShipBlocks.forget();
        MapRefresh.forget();
        lights = Collections.emptyList();
    }

    /** How many lamps of the world light ships now (for tests). */
    public int worldLampCount() {
        return worldLamps.count();
    }

    // ---- ship lamps between ticks (0.11.3) --------------------------------------------------------------------------

    /**
     * What the events cost and did, for tests: {chunks heard, of them a ship's; blocks that give light changed, of them on a
     * ship; world lamps drawn on the ship they went to; flushes before a frame; nanoseconds in the events; in the flushes;
     * the longest event; the longest flush}.
     */
    private final long[] events = new long[10];

    public long[] eventStats() {
        // and since 0.11.5 {lamps of the world drawn where they were, handed to their ship, given up}
        long[] bridges = shipLamps.bridgeStats();
        long[] all = java.util.Arrays.copyOf(events, events.length + bridges.length);
        System.arraycopy(bridges, 0, all, events.length, bridges.length);
        return all;
    }

    /** How many lamps of the world are drawn where they were, waiting for the ship that took them (for tests). */
    public int bridgedLampCount() {
        return shipLamps.bridgedCount();
    }

    /** A chunk packet came, before Valkyrien Skies may hold it for a ship this client doesn't know yet (0.11.5). */
    void chunkPacket(ClientLevel level, int chunkX, int chunkZ) {
        if (!ShipLamps.EVENTS || ShipLamps.BRIDGE_NANOS <= 0) return;
        LivelyConfig config = LivelyConfig.get();
        if (config.enable && config.vs_support && Ships.available()) shipLamps.chunkPacket(level, chunkX, chunkZ);
    }

    /** How many lamps the world gave ships are drawn ahead of their chunks now (for tests). */
    public int expectedLampCount() {
        return shipLamps.expectedCount();
    }

    /** A chunk came to this client (the client level's {@code onChunkLoaded}; Valkyrien Skies calls it for a ship's chunk too). */
    void chunkLoaded(ClientLevel level, int chunkX, int chunkZ) {
        if (!ShipLamps.EVENTS) return;
        long t0 = System.nanoTime();
        events[0]++;
        LivelyConfig config = LivelyConfig.get();
        if (config.enable && config.vs_support && Ships.available()) {
            if (shipLamps.chunkArrived(level, chunkX, chunkZ)) events[1]++;
        }
        long took = System.nanoTime() - t0;
        events[6] += took;
        if (took > events[8]) events[8] = took;
    }

    /**
     * A block that gives light, before or after, changed on this client (the client level's {@code setBlocksDirty}): on a
     * ship, that ship is looked at again before the next frame; a lamp of the world gone where a ship just came is drawn on
     * that ship until its chunk comes.
     */
    void lampChanged(ClientLevel level, net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState was,
                     net.minecraft.world.level.block.state.BlockState now) {
        if (!ShipLamps.EVENTS) return;
        long t0 = System.nanoTime();
        events[2]++;
        LivelyConfig config = LivelyConfig.get();
        if (config.enable && config.vs_support && Ships.available()) {
            if (shipLamps.lampChanged(level, pos)) events[3]++;
            else if (now.getLightEmission() < was.getLightEmission() && shipLamps.departed(level, pos, was, now, config)) events[4]++;
        }
        long took = System.nanoTime() - t0;
        events[6] += took;
        if (took > events[8]) events[8] = took;
    }

    /** Whether an event since the last tick asks for the lights to be given again before the next frame. */
    boolean eventsPending() {
        return shipLamps.pending();
    }

    void dropEvents() {
        shipLamps.dropMarks();
    }

    /**
     * Before a frame, when an event named a ship since the last tick: that ship's lamps are looked for again and given now,
     * in place of its own lights in what was given at the tick, the rest left as they were. Its lamps show at once.
     * Nothing is done when no event named a ship.
     */
    void flushEvents(ClientLevel level) {
        if (!shipLamps.pending()) return;
        long t0 = System.nanoTime();
        LivelyConfig config = LivelyConfig.get();
        if (!config.enable) {
            shipLamps.dropMarks();
            return;
        }
        Falloff falloff = Falloff.parse(config.client.falloff, Falloff.DIAMOND);
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        List<DynamicLight> fresh = new ArrayList<>();
        long[] replaced = shipLamps.refreshMarked(level, camera, config, falloff, fresh);
        if (replaced.length == 0 && fresh.isEmpty()) {
            // only a ship chunk still waiting for its ship: nothing to give yet
            events[7] += System.nanoTime() - t0;
            return;
        }
        events[5]++;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet drop = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(replaced);
        for (DynamicLight light : fresh) drop.add(light.ownerKey);
        List<DynamicLight> was = lights;
        List<DynamicLight> now = new ArrayList<>(was.size() + fresh.size());
        for (DynamicLight light : was) {
            if (light.kind == DynamicLight.Kind.SHIP_LAMP && drop.contains(light.ownerKey)) continue;
            now.add(light);
        }
        for (DynamicLight light : fresh) {
            now.add(light);
            // the next tick finds it shown: no wait for its slab then either
            Hold hold = holds.get(light.ownerKey);
            if (hold == null) holds.put(light.ownerKey, hold = new Hold());
            hold.lastSeen = tick;
            hold.ready = true;
            hold.shown = 1f;
        }
        lights = Collections.unmodifiableList(now);
        long took = System.nanoTime() - t0;
        events[7] += took;
        if (took > events[9]) events[9] = took;
    }

    /** How many merged lights there are now, the ones easing out included (for tests). */
    public int clusterCount() {
        return clusters.count();
    }

    /** One client tick: gathers, fades and publishes the lights. */
    public void tick(ClientLevel level) {
        LivelyConfig config = LivelyConfig.get();
        tick = level.getGameTime();
        ticks++;
        itemBob = !"false".equalsIgnoreCase(System.getProperty("livelylighting.itemLightBob", "true"));
        drawnPlace = !"false".equalsIgnoreCase(System.getProperty("livelylighting.drawnPlace", "true"));
        frameFades = !"false".equalsIgnoreCase(System.getProperty("livelylighting.frameFades", "true"));
        List<DynamicLight> out = new ArrayList<>();
        if (!config.enable) {
            fades.clear();
            apiLast.clear();
            clusters.forget();
            holds.clear();
            lights = Collections.emptyList();
            return;
        }
        Falloff falloff = Falloff.parse(config.client.falloff, Falloff.DIAMOND);
        Minecraft mc = Minecraft.getInstance();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        double cull = config.light_cull_distance > 0 ? config.light_cull_distance : 192;
        int max = Math.max(1, config.max_light_sources);

        List<Entity> candidates = new ArrayList<>();
        Map<Entity, Vec3> places = new HashMap<>();
        boolean ships = Ships.available();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity.isSpectator()) continue;
            if (!shouldCheck(entity, config)) continue;
            // where the entity is in the world: an item frame on a ship lives in the shipyard, millions of blocks off (0.6.1)
            Vec3 at = entity.position();
            if (ships) {
                ShipRef ship = Ships.managing(entity);
                if (ship != null) {
                    Vec3 w = ship.toWorld(at);
                    if (w != null) at = w;
                }
            }
            double dx = Math.abs(at.x - camera.x), dy = Math.abs(at.y - camera.y), dz = Math.abs(at.z - camera.z);
            if (Math.max(dx, Math.max(dy, dz)) > cull) continue;
            places.put(entity, at);
            candidates.add(entity);
        }
        candidates.sort((a, b) -> Double.compare(places.get(a).distanceToSqr(camera), places.get(b).distanceToSqr(camera)));
        int count = 0;
        for (Entity entity : candidates) {
            if (count >= max) break;
            if (collectEntity(entity, level, config, falloff, out)) count++;
        }
        shipLamps.collect(level, camera, config, falloff, out);
        contraptionLamps.collect(level, camera, config, falloff, out);
        shipFires.collect(level, camera, cull, config, falloff, out);
        // the world's lamps for the ships beside them (0.9.0)
        worldLamps.collect(level, camera, config, out);
        collectApi(level, config, falloff, out);
        // lights near each other merge into one larger light (0.6.3)
        clusters.collect(config, falloff, camera, level, out);
        // a new light waits dark for the slab that keeps it behind walls (0.6.4)
        hold(config, out);
        // the ships' blocks for the volume the light is propagated through (Colorful Lighting's worker reads the snapshot)
        ShipBlocks.snapshot(level, shipLamps, worldLamps, out);
        // fades that were not wanted this tick run out
        fades.entrySet().removeIf(e -> tick - e.getValue().lastSeen > 1200);
        looks.values().removeIf(l -> ticks - l.seen > 40);
        lights = Collections.unmodifiableList(out);
    }

    /**
     * New lights wait for their slab (0.6.4, {@code client.hold_new_lights}). Colorful Lighting learns of a light the frame after
     * it is first given and builds its slab on a worker; until that is uploaded the shaders drew the light with nothing in its
     * way, so a torch taken out behind a wall lit the room beyond for a tick or two. A new light is now given at a level that
     * shows nothing, with its own reach (so its slab is the one it keeps), until Colorful Lighting holds its slab or
     * {@link #HOLD_TICKS} have passed, and then let up over two ticks, drawn between ticks. Where no slabs are used (the
     * lightmap renderer, transmission off, no Colorful Lighting) nothing waits. The merged lights do the same themselves.
     */
    private void hold(LivelyConfig config, List<DynamicLight> out) {
        if (!config.client.hold_new_lights) {
            holds.clear();
            return;
        }
        for (int i = 0; i < out.size(); i++) {
            DynamicLight light = out.get(i);
            if (light.kind == DynamicLight.Kind.CLUSTER) continue;
            Hold hold = holds.get(light.ownerKey);
            if (hold == null) {
                holds.put(light.ownerKey, hold = new Hold());
                // a ship's lamp that came with its ship or that an event found shows at once (0.11.3): the world's light it
                // takes over was there a moment ago, and its slab takes some frames while a held light waits a tick or more
                if (ColorfulBridge.slabReady(light.ownerKey) || light.kind == DynamicLight.Kind.SHIP_LAMP && shipLamps.drawnAtOnce(light.ownerKey)) {
                    hold.ready = true;
                    hold.shown = 1f;
                }
            }
            hold.lastSeen = tick;
            if (!hold.ready) {
                if (!ColorfulBridge.slabReady(light.ownerKey) && ++hold.age <= HOLD_TICKS) {
                    out.set(i, light.withLevel(Math.min(light.level, ClientClusters.HIDDEN), null, 0f));
                    continue;
                }
                hold.ready = true;
                // a lamp block shows whole once its slab is there, as a lamp placed in the world does (0.11.3)
                if (light.kind == DynamicLight.Kind.SHIP_LAMP && ShipLamps.EVENTS) hold.shown = 1f;
            }
            if (hold.shown >= 1f) continue;
            final float was = hold.shown, now = Math.min(1f, was + REVEAL_STEP);
            hold.shown = now;
            final DynamicLight full = light;
            out.set(i, light.withLevel(light.level * now, pt -> full.levelAtFrame(pt) * (pt >= 1.0f ? now : was + (now - was) * Math.max(0f, pt)),
                    light.glowLevel * now));
        }
        holds.values().removeIf(h -> h.lastSeen != tick);
    }

    /**
     * Other mods' lights through Camafy's DynamicLights (kart headlights, an NPC's torch), faded like the mod's own: a light
     * given this tick fades in to its level; one no longer given fades out where it was last seen.
     */
    private void collectApi(ClientLevel level, LivelyConfig config, Falloff falloff, List<DynamicLight> out) {
        if (!net.camacraft.camafy.light.DynamicLights.hasProviders() && apiLast.isEmpty()) return;
        List<net.camacraft.camafy.light.LightSource> sources = new ArrayList<>();
        net.camacraft.camafy.light.DynamicLights.collect(level, 1.0f, sources::add);
        Map<Long, net.camacraft.camafy.light.LightSource> now = new HashMap<>();
        for (net.camacraft.camafy.light.LightSource src : sources) now.put(src.key(), src);
        // the ones that went away this tick: faded out at their last position
        for (Map.Entry<Long, net.camacraft.camafy.light.LightSource> e : apiLast.entrySet()) {
            if (now.containsKey(e.getKey())) continue;
            net.camacraft.camafy.light.LightSource last = e.getValue();
            float lvl = fadeLevel(last.key() ^ API_KEY_BIT, 0f, config.smoothing, config);
            if (lvl > 0) {
                now.put(last.key(), last);
                addApi(level, last, lvl, falloff, out, false);
            }
        }
        for (net.camacraft.camafy.light.LightSource src : sources) {
            float lvl = fadeLevel(src.key() ^ API_KEY_BIT, src.level(), config.smoothing, config);
            if (lvl <= 0) continue;
            addApi(level, src, lvl, falloff, out, true);
        }
        apiLast.clear();
        apiLast.putAll(now);
    }

    private void addApi(ClientLevel level, net.camacraft.camafy.light.LightSource src, float lvl, Falloff falloff, List<DynamicLight> out, boolean live) {
        long key = src.key() ^ API_KEY_BIT;
        final Vec3 tickPos = src.pos();
        final Vec3 tickDir = src.direction();
        DynamicLight.Mover mover = !live ? pt -> tickPos : pt -> {
            net.camacraft.camafy.light.LightSource at = apiAt(level, pt, src.key());
            return at == null ? tickPos : at.pos();
        };
        DynamicLight.Mover dir = !src.isSpot() ? null : !live ? pt -> tickDir : pt -> {
            net.camacraft.camafy.light.LightSource at = apiAt(level, pt, src.key());
            return at == null || at.direction() == null ? tickDir : at.direction();
        };
        // the reach follows the faded level for a point; a spot keeps its range and dims
        float range = src.range() > 0f ? src.range() : src.isSpot() ? 32f : lvl;
        // the carrier's glow fades with the light
        float glow = src.glows() && src.level() > 0f ? src.glowLevel() * Math.min(1f, lvl / src.level()) : 0f;
        DynamicLight light = new DynamicLight(key, DynamicLight.Kind.API, mover, dir, lvl, src.rgb(), src.isSpot() ? LightShape.SPOT : LightShape.POINT,
                src.isSpot() ? src.outerDegrees() : 0f, Math.max(1f, range), falloff, glow > 0f ? src.glowEntity() : -1, glow);
        // a headlight block of the world stays where it is (0.14.1); one on a ship goes past the world's blocks
        light.fixed = Headlights.isHeadlightKey(src.key()) && !Headlights.onShipKey(src.key());
        out.add(light);
    }

    /**
     * How bright an entity is drawn at least by the lights it carries that ask for it (0.6.2; Camafy's {@code LightSource.glow}),
     * and whoever rides such an entity with it; 0 for none. Render thread, per entity drawn.
     */
    public int glowOf(Entity entity) {
        List<DynamicLight> ls = lights;
        if (ls.isEmpty()) return 0;
        int id = entity.getId();
        float best = 0f;
        for (DynamicLight l : ls) {
            if (l.glowEntity < 0 || l.glowLevel <= best) continue;
            if (l.glowEntity == id || rides(entity, l.glowEntity)) best = l.glowLevel;
        }
        return Math.round(best);
    }

    /**
     * The glow of {@link #glowOf} with its light's colour (0.6.5): {@code level << 24 | 0xRRGGBB}, white for a light without a
     * colour of its own; 0 for none.
     */
    public int glowColorOf(Entity entity) {
        List<DynamicLight> ls = lights;
        if (ls.isEmpty()) return 0;
        int id = entity.getId();
        float best = 0f;
        int rgb = 0xFFFFFF;
        for (DynamicLight l : ls) {
            if (l.glowEntity < 0 || l.glowLevel <= best) continue;
            if (l.glowEntity == id || rides(entity, l.glowEntity)) {
                best = l.glowLevel;
                // a rainbow's colour at the frame being drawn (0.13.3)
                int shown = LightData.isRainbow(l.rgb) ? LightData.rainbowAt(l.rgb, rainbowFrameTicks(entity)) : l.rgb < 0 ? -1 : LightData.shown(l.rgb);
                rgb = shown < 0 ? 0xFFFFFF : shown & 0xFFFFFF;
            }
        }
        int level = Math.min(15, Math.round(best));
        return level <= 0 ? 0 : level << 24 | rgb;
    }

    /**
     * The keys of the lights an entity is not to be lit by (0.6.5): the ones that glow on it or on what it rides (a kart's
     * headlights and its driver), and the beams it holds itself. They start at the entity and point away from it; lit by them,
     * a flashlight's holder flashed bright whenever the cone's edge passed over the body. Null for none.
     */
    @Nullable
    public long[] ownKeysOf(Entity entity) {
        List<DynamicLight> ls = lights;
        if (ls.isEmpty()) return null;
        int id = entity.getId();
        long[] own = null;
        int n = 0;
        for (DynamicLight l : ls) {
            boolean mine = l.glowEntity >= 0 && (l.glowEntity == id || rides(entity, l.glowEntity));
            if (!mine && l.isSpot() && (l.kind == DynamicLight.Kind.ENTITY || l.kind == DynamicLight.Kind.FORCED) && (l.ownerKey >>> 8) == id) mine = true;
            if (!mine) continue;
            if (own == null) own = new long[2];
            else if (n == own.length) own = java.util.Arrays.copyOf(own, n * 2);
            own[n++] = l.ownerKey;
        }
        return own == null ? null : n == own.length ? own : java.util.Arrays.copyOf(own, n);
    }

    /** The game's time of the frame being drawn, for a rainbow's colour (0.13.3). Render thread. */
    private static double rainbowFrameTicks(Entity entity) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return net.camacraft.camafy.light.Rainbow.ticks(entity.level(), mc.getPartialTick());
    }

    private static boolean rides(Entity entity, int vehicleId) {
        for (Entity v = entity.getVehicle(); v != null; v = v.getVehicle()) if (v.getId() == vehicleId) return true;
        return false;
    }

    /** The API lights at a moment of the frame, collected once per frame (1 = the tick's own positions). */
    private net.camacraft.camafy.light.LightSource apiAt(ClientLevel level, float partialTick, long key) {
        if (partialTick >= 1.0f) return null;
        if (apiFramePartialTick != partialTick || apiFrameTick != tick) {
            apiFrame.clear();
            net.camacraft.camafy.light.DynamicLights.collect(level, partialTick, s -> apiFrame.put(s.key(), s));
            apiFramePartialTick = partialTick;
            apiFrameTick = tick;
        }
        return apiFrame.get(key);
    }

    /** Fades a source's level toward what is wanted (the server module's fade_in_rate and trail_decay_rate), 0 when out. */
    private float fadeLevel(long key, float wanted, boolean smoothing, LivelyConfig config) {
        Fade fade = fades.get(key);
        if (!smoothing) {
            if (wanted <= 0) {
                fades.remove(key);
                return 0;
            }
            if (fade == null) fades.put(key, fade = new Fade());
            fade.lastSeen = tick;
            fade.established = fade.held = wanted;
            return wanted;
        }
        if (fade == null) {
            if (wanted <= 0) return 0;
            fades.put(key, fade = new Fade());
        }
        fade.lastSeen = tick;
        int fadeIn = Math.max(1, config.fade_in_rate), decay = Math.max(1, config.trail_decay_rate);
        if (wanted > 0) {
            fade.established = Math.min(wanted, fade.established + fadeIn);
            fade.held = fade.established;
        } else {
            fade.established = 0;
            fade.held = Math.max(0, fade.held - decay);
            if (fade.held <= 0) fades.remove(key);
        }
        return fade.held;
    }

    /** The dynamic light (0 to 15) this client's lights give a world position, for Camafy's DynamicLights.lightAt. */
    public float levelAt(Vec3 pos) {
        return levelAt(pos.x, pos.y, pos.z);
    }

    /** {@link #levelAt(Vec3)} at a point given by its coordinates (0.12.2). */
    public float levelAt(double x, double y, double z) {
        List<DynamicLight> all = lights;
        if (all.isEmpty()) return 0f;
        double best = 0;
        if (all.size() >= INDEX_FROM) {
            // only the lights whose reach touches this 16-block column (0.6.6; for any number of lights since 0.12.2)
            Columns columns = index;
            if (columns == null || columns.of != all) index = columns = new Columns(all);
            if (columns.none) return 0f;
            DynamicLight[] near = columns.at(x, z);
            if (near != null) {
                for (DynamicLight light : near) {
                    double l = light.levelAt(x, y, z);
                    if (l > best) best = l;
                }
            }
            for (DynamicLight light : columns.wide) {
                double l = light.levelAt(x, y, z);
                if (l > best) best = l;
            }
            return (float) Math.min(15, best);
        }
        for (DynamicLight light : all) {
            double l = light.levelAt(x, y, z);
            if (l > best) best = l;
        }
        return (float) Math.min(15, best);
    }

    /**
     * From this many lights on, {@link #levelAt} looks the lights up by column (0.6.6): the game asks the client's raw
     * brightness some hundreds of times a frame, and every question went through every light (a tenth of the render thread
     * with 256 lights). Since 0.12.2 from the first light: the world's block light layer is asked once a map pixel by Xaero's
     * map writer, and most of those places are out of every light's reach. {@code -Dlivelylighting.lightIndexFrom=100000}
     * for the way before 0.6.6, {@code 24} for the way before 0.12.2.
     */
    private static final int INDEX_FROM = Math.max(1, Integer.getInteger("livelylighting.lightIndexFrom", 1));
    private volatile Columns index;

    /** The lights of one tick by the 16-block columns their reach touches; built at the tick's first question. */
    private static final class Columns {
        final List<DynamicLight> of;
        /** Lights that reach further than 128 blocks: asked every time. */
        final List<DynamicLight> wide = new ArrayList<>(0);
        private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<DynamicLight[]> cells = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();

        /** No light of the tick gives light to anything that asks (0.12.2): only absorbers, world lamps for ships, dark lights. */
        final boolean none;

        Columns(List<DynamicLight> lights) {
            of = lights;
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<DynamicLight>> lists = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
            for (DynamicLight light : lights) {
                // what DynamicLight.levelAt answers 0 for everywhere is left out (0.12.2)
                if (!(light.level > 0f) || light.kind == DynamicLight.Kind.WORLD_LAMP
                        || net.cama.livelylighting.dynamiclighting.engine.LightData.isAbsorber(light.rgb)) continue;
                // a point light's falloff ends at its level (by its stretch), a beam's at its range (0.12.2: the range alone before)
                double reach = Math.max(0.0, Math.min(light.range, light.reach()));
                if (!(reach <= 128.0)) {
                    wide.add(light);
                    continue;
                }
                int x0 = cell(light.pos.x - reach), x1 = cell(light.pos.x + reach), z0 = cell(light.pos.z - reach), z1 = cell(light.pos.z + reach);
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) lists.computeIfAbsent(key(x, z), k -> new ArrayList<>(4)).add(light);
                }
            }
            for (var e : lists.long2ObjectEntrySet()) cells.put(e.getLongKey(), e.getValue().toArray(new DynamicLight[0]));
            none = cells.isEmpty() && wide.isEmpty();
        }

        @Nullable
        DynamicLight[] at(double x, double z) {
            return cells.get(key(cell(x), cell(z)));
        }

        private static int cell(double v) {
            return (int) Math.floor(v) >> 4;
        }

        private static long key(int x, int z) {
            return ((long) x << 32) | (z & 0xFFFFFFFFL);
        }
    }

    private static boolean shouldCheck(Entity entity, LivelyConfig config) {
        if (entity instanceof LivingEntity || entity instanceof ItemEntity || entity instanceof Creeper || entity instanceof PrimedTnt || entity instanceof ItemFrame) return true;
        return config.enable_entity_lights || ClientLightMode.forcedLevel(entity.getUUID()) != null;
    }

    /** The entity's lights this tick (one per slot with cluster_growing, else one combined); true when it gives any. */
    private boolean collectEntity(Entity entity, ClientLevel level, LivelyConfig config, Falloff falloff, List<DynamicLight> out) {
        // the client module draws the lights that absorb (0.8.0); nobody else is given them
        LightCalculator.absorbers(true);
        try {
            return collectEntityLights(entity, level, config, falloff, out);
        } finally {
            LightCalculator.absorbers(false);
        }
    }

    private boolean collectEntityLights(Entity entity, ClientLevel level, LivelyConfig config, Falloff falloff, List<DynamicLight> out) {
        if (ClientLightMode.disabled(entity.getUUID())) return false;
        boolean any = false;
        Integer forced = ClientLightMode.forcedLevel(entity.getUUID());
        if (forced != null) {
            return add(entity, 9, LightCalculator.EMPTY_LIGHT_DATA.withLevel(forced), null, config, falloff, out, DynamicLight.Kind.FORCED);
        }
        if (config.experimental.cluster_growing && entity instanceof LivingEntity living) {
            any |= add(entity, 1, LightCalculator.getItemLightLevel(living.getMainHandItem(), entity, level, config), living.getMainHandItem(), config, falloff, out, DynamicLight.Kind.ENTITY);
            any |= add(entity, 2, LightCalculator.getItemLightLevel(living.getOffhandItem(), entity, level, config), living.getOffhandItem(), config, falloff, out, DynamicLight.Kind.ENTITY);
            int slot = 3;
            for (EquipmentSlot s : EquipmentSlot.values()) {
                if (s.getType() == EquipmentSlot.Type.ARMOR) {
                    any |= add(entity, slot++, LightCalculator.getItemLightLevel(living.getItemBySlot(s), entity, level, config), living.getItemBySlot(s), config, falloff, out, DynamicLight.Kind.ENTITY);
                }
            }
            if (config.curios_lighting && CuriosLights.loaded()) {
                LightData curios = LightCalculator.EMPTY_LIGHT_DATA;
                ItemStack brightest = null;
                for (ItemStack worn : CuriosLights.worn(living)) {
                    LightData one = LightCalculator.getItemLightLevel(worn, entity, level, config);
                    if (one.level > curios.level) {
                        curios = one;
                        brightest = worn;
                    }
                }
                any |= add(entity, 7, curios, brightest, config, falloff, out, DynamicLight.Kind.ENTITY);
            }
            if (entity instanceof EnderMan enderman && enderman.getCarriedBlock() != null) {
                ItemStack carried = new ItemStack(enderman.getCarriedBlock().getBlock());
                any |= add(entity, 8, LightCalculator.getItemLightLevel(carried, entity, level, config), carried, config, falloff, out, DynamicLight.Kind.ENTITY);
            }
            any |= add(entity, 0, LightCalculator.getEntityLightLevel(entity, level, config), null, config, falloff, out, DynamicLight.Kind.ENTITY);
            return any;
        }
        LightData best = LightCalculator.getBestLightLevel(entity, level, config);
        // a frame's or a dropped item's colour is the item's; a mob's is its own, then what it holds, then fire
        ItemStack shown = entity instanceof ItemFrame frame ? frame.getItem() : entity instanceof ItemEntity item ? item.getItem() : null;
        return add(entity, 0, best, shown, config, falloff, out, entity instanceof ItemEntity ? DynamicLight.Kind.ITEM_ENTITY : DynamicLight.Kind.ENTITY);
    }

    /**
     * Fades one source toward its wanted level and, if it still shines, adds its light. {@code stack} is the item the light
     * comes from when one slot is known (its colour), else the entity's colour as Colorful Lighting resolves it.
     */
    private boolean add(Entity entity, int slot, LightData data, @Nullable ItemStack stack, LivelyConfig config, Falloff falloff, List<DynamicLight> out, DynamicLight.Kind kind) {
        long key = ((long) entity.getId() << 8) | (slot & 0xFF);
        boolean smoothing = config.smoothing && (config.smoothing_all_entities || entity instanceof Player);
        float wanted = data.level;
        float level;
        float before = Float.NaN;
        Fade fade = fades.get(key);
        if (!smoothing) {
            level = wanted;
            if (wanted <= 0) {
                fades.remove(key);
                return false;
            }
            if (fade == null) fades.put(key, fade = new Fade());
            fade.lastSeen = tick;
            fade.established = fade.held = wanted;
        } else {
            boolean fresh = fade == null;
            if (fresh) {
                if (wanted <= 0) return false;
                fades.put(key, fade = new Fade());
            }
            // the level shown at the last tick, to be drawn from through the frames up to this one (0.12.1)
            before = fresh ? 0f : fade.held;
            fade.lastSeen = tick;
            int fadeIn = Math.max(1, config.fade_in_rate), decay = Math.max(1, config.trail_decay_rate);
            if (wanted > 0) {
                fade.established = Math.min(wanted, fade.established + fadeIn);
                fade.held = fade.established;
            } else {
                fade.established = 0;
                fade.held = Math.max(0, fade.held - decay);
                if (fade.held <= 0) {
                    fades.remove(key);
                    return false;
                }
            }
            level = fade.held;
        }
        if (level <= 0) return false;
        // a fade drawn between the ticks (0.12.1): from the level shown at the last tick to this tick's, frame by frame; it
        // stepped two levels a tick (fade_in_rate, trail_decay_rate) and a dropped torch's light came and went in steps
        DynamicLight.FrameLevel fadeFrames = null;
        float reachLevel = level;
        if (frameFades && !Float.isNaN(before) && before != level) {
            final float from = before, to = level;
            fadeFrames = pt -> pt >= 1.0f ? to : from + (to - from) * Math.max(0f, pt);
            reachLevel = Math.max(from, to);
        }
        // the light sits at the eye (a dropped item at its centre), where the server module anchors it, and goes with
        // the entity through the frame; a shipyard resident (an item frame on a ship) at its place in the world
        ShipRef ship = Ships.available() ? Ships.managing(entity) : null;
        DynamicLight.Mover mover;
        if (ship != null) {
            mover = pt -> {
                Vec3 p = eye(entity, pt);
                Vec3 w = ship.toWorld(p, pt >= 1.0f ? ShipRef.Pose.TICK : ShipRef.Pose.RENDER);
                return w == null ? p : w;
            };
        } else {
            mover = pt -> eye(entity, pt);
        }
        DynamicLight.Mover direction = null;
        boolean headlight = false;
        LightShape shape = data.shape;
        float cone = data.coneDegrees;
        float dataRange = data.range;
        if (wanted > 0) {
            fade.shape = shape;
            fade.cone = cone;
            fade.range = dataRange;
        } else if (fade.shape != null) {
            // a light fading out is the light it was (0.7.1): a beam switched off took the empty definition's shape and
            // lit a pool round its holder for the ticks of the fade
            shape = fade.shape;
            cone = fade.cone;
            dataRange = fade.range;
        }
        // a laser points from a body or a frame; a dropped one points nowhere (0.12.0)
        if (shape == LightShape.LASER && !(entity instanceof LivingEntity) && !(entity instanceof ItemFrame)) return false;
        if (shape == LightShape.LASER && entity instanceof ItemFrame laserFrame) {
            // along the frame's facing, turned with its ship
            Vec3 local = Vec3.atLowerCornerOf(laserFrame.getDirection().getNormal());
            direction = ship == null ? pt -> local : pt -> {
                Vec3 d = ship.dirToWorld(local);
                return d == null ? local : d;
            };
        } else if (shape == LightShape.LASER && entity instanceof net.minecraft.world.entity.decoration.ArmorStand stand) {
            // an armor stand's beam points and starts where its item is drawn (0.12.2): its arm's pose, its body's yaw and any
            // turn the stand is drawn with; it pointed along the head's yaw, which a placed stand never sets
            final int standSide = laserSide(entity, slot);
            final DynamicLight.Mover body = mover;
            direction = pt -> HeldPoses.standAxis(stand, standSide, pt, ship);
            mover = pt -> HeldPoses.standLens(stand, standSide, pt, ship, body);
        } else if (shape == LightShape.SPOT || shape == LightShape.LASER) {
            // a light in the hand trails a quick turn and nods with the walk (0.12.1), by the viewer's own settings
            boolean hand = HandAim.inHand(entity, slot);
            final float sway = hand ? (float) Math.max(0.0, Math.min(1.0, config.client.hand_sway)) : 0f;
            final float bob = hand ? (float) Math.max(0.0, Math.min(1.0, config.client.hand_bob)) : 0f;
            if (entity instanceof LivingEntity && !(entity instanceof net.minecraft.client.player.LocalPlayer)) {
                // another body: between the looks this engine saw at its last two ticks (the local player's own beam
                // follows the mouse through the frame, as the game's view of it does)
                final Look look = lookOf(entity);
                final Vec3 v0 = look.v0, v1 = look.v1, l0 = look.lag0, l1 = look.lag1;
                if (sway > 0f || bob > 0f) {
                    direction = pt -> pt >= 1.0f ? HandAim.remote(entity, v1, l1, 1.0f, sway, bob)
                            : HandAim.remote(entity, between(v0, v1, pt), between(l0, l1, pt), pt, sway, bob);
                } else {
                    direction = pt -> pt >= 1.0f ? v1 : between(v0, v1, pt);
                }
            } else if (entity instanceof net.minecraft.client.player.LocalPlayer local && (sway > 0f || bob > 0f)) {
                direction = pt -> HandAim.local(local, Math.min(1.0f, pt), sway, bob);
            } else {
                direction = pt -> entity instanceof LivingEntity ? entity.getViewVector(pt) : entity.getLookAngle();
            }
            if (shape == LightShape.SPOT && hand && stack != null && entity instanceof LivingEntity
                    && net.cama.livelylighting.compat.pointblank.PointBlankGuns.isGun(stack)) {
                // a light on a Point Blank gun shines from its attachment under the barrel as the gun is drawn (0.12.3,
                // compat.pointblank.GunPoses); from the eye where that isn't known yet or sits inside a block (a wall the
                // holder stands against), where the light would be shut in
                HeldPoses.want(entity);
                final int gunSide = laserSide(entity, slot);
                final DynamicLight.Mover atEye = mover;
                mover = pt -> {
                    Vec3 lens = HeldPoses.origin(entity, gunSide, pt);
                    return lens != null && open(entity.level(), lens) ? lens : atEye.at(pt);
                };
                // and along the barrel as the gun is drawn (0.12.4, HeldPoses.gunAxis): it sways, bobs and is lowered with the gun
                final DynamicLight.Mover look = direction;
                direction = pt -> {
                    Vec3 barrel = HeldPoses.gunAxis(entity, gunSide, pt);
                    return barrel != null ? barrel : look.at(pt);
                };
            }
        } else if (ship != null && entity instanceof ItemFrame frame && config.client.frames_on_ships_are_headlights
                && (frame instanceof net.minecraft.world.entity.decoration.GlowItemFrame || config.client.plain_frames_are_headlights)) {
            // a lit item in a glow item frame on a ship is a headlight: a cone along the frame's facing, turned with the ship
            // (0.6.1); a plain frame keeps the item's round light (0.10.2), so a ship can store lights without casting beams
            Vec3 local = Vec3.atLowerCornerOf(frame.getDirection().getNormal());
            direction = pt -> {
                Vec3 d = ship.dirToWorld(local);
                return d == null ? local : d;
            };
            shape = LightShape.SPOT;
            cone = LightShape.DEFAULT_CONE_DEGREES;
            headlight = true;
        }
        // the reach follows the faded level for a point (the wanted level is 0 while a light fades out); a spot keeps its range
        float range = dataRange > 0 ? dataRange : shape == LightShape.SPOT ? LightShape.DEFAULT_SPOT_RANGE
                : shape == LightShape.LASER ? LightShape.DEFAULT_LASER_RANGE : reachLevel;
        // a lit frame on a ship drawn at another size is one of its lamps: its reach goes with the ship's scale (0.6.8)
        float stretch = 1f;
        if (ship != null && entity instanceof ItemFrame) {
            double scale = net.cama.livelylighting.source.ShipLampScale.of(ship, config);
            if (shape == LightShape.SPOT) {
                range = net.cama.livelylighting.source.ShipLampScale.spotRange(range, scale);
            } else if (shape == LightShape.POINT && scale != 1.0 && dataRange <= 0) {
                stretch = net.cama.livelylighting.source.ShipLampScale.stretch(level, scale, Math.max(15, Math.min(48, config.client.scaled_lamp_max_reach)));
                range = level * stretch;
            }
        }
        // a definition without a colour takes Colorful Lighting's for the stack, or for the entity (its own, what it holds, fire)
        int rgb = data.color;
        // a rainbow starts where its carrier's does and runs at its carrier's pace (0.15.2)
        if (config.client.rainbow_variety) rgb = net.cama.livelylighting.dynamiclighting.engine.LightData.rainbowOf(rgb, entity.getUUID());
        if (wanted > 0) {
            if (rgb < 0) rgb = stack != null && !stack.isEmpty() ? LightColors.ofItem(stack) : LightColors.ofEntity(entity);
            if (rgb >= 0) colours.put(key, rgb);
        } else {
            Integer kept = colours.get(key);
            if (kept != null) rgb = kept; // a light fading out keeps the colour it had
        }
        if (wanted <= 0 && fade == null) colours.remove(key);
        // whoever holds a beam is drawn a little lit in its colour (0.6.5, client.spot_holder_glow): the beam points away from them
        boolean absorbs = net.cama.livelylighting.dynamiclighting.engine.LightData.isAbsorber(rgb);
        if (shape == LightShape.LASER && direction != null) {
            // its holder's drawn item is caught while a laser is carried (0.12.2, HeldPoses)
            HeldPoses.want(entity);
            // a laser (0.12.0): its light is a small one where the beam lands, traced each frame; the beam is drawn by Laser
            Laser laser = new Laser(entity, mover, direction, range, laserSide(entity, slot), wanted > 0, rgb);
            // behind stained glass the spot's light takes the colour the beam has there, and tinted glass dims it (0.12.2)
            int landRgb = wanted > 0 ? laser.landingRgb(rgb) : rgb;
            float landLevel = wanted > 0 ? Math.max(0.5f, level * laser.landingShare()) : level;
            float reach = (float) Math.max(0.5, Math.min(Math.min(8.0, config.client.laser_spot_reach), landLevel));
            DynamicLight landing = new DynamicLight(key, kind, laser::spot, null, landLevel, landRgb, LightShape.POINT, 0f, reach, falloff,
                    -1, 0f, null, reach / landLevel);
            landing.laser = laser;
            out.add(landing);
            return true;
        }
        float holderGlow = !absorbs && shape == LightShape.SPOT && direction != null && entity instanceof LivingEntity
                ? Math.min(Math.max(0, Math.min(15, config.client.spot_holder_glow)), level) : 0f;
        // a headlight on a ship (0.7.1): its frame is drawn lit, and a dim light round it shows the ship it is on
        float spill = headlight && !absorbs ? Math.min(Math.max(0, Math.min(15, config.client.headlight_spill)), level) : 0f;
        if (spill > 0f) holderGlow = spill;
        // an entity definition's glow (0.13.3): the entity drawn at least that bright in its light's colour, its own light left
        // out of it; it fades with the light
        if (data.glow > 0f && !absorbs && (stack == null || stack.isEmpty()) && shape == LightShape.POINT && data.level > 0)
            holderGlow = Math.max(holderGlow, Math.min(15f, data.glow) * Math.min(1f, level / data.level));
        DynamicLight held = new DynamicLight(key, kind, mover, direction, level, rgb, shape, cone, Math.max(stretch < 1f ? 0.5f : 1f, range), falloff,
                holderGlow > 0f ? entity.getId() : -1, holderGlow, stretch == 1f ? fadeFrames : null, stretch);
        // a spot's focus, the fully lit share of its cone (0.12.4, a definition's "focus")
        if (shape == LightShape.SPOT && !headlight) held.focus = data.focus;
        held.fixed = shape == LightShape.SPOT && ship == null && entity instanceof ItemFrame;
        out.add(held);
        if (spill > 0f) {
            // a level lost over less than a block: bright at the frame, gone a few blocks on (0.7.2: it reached as far as its level)
            float reach = (float) Math.max(0.5, Math.min(spill, config.client.headlight_spill_reach));
            out.add(new DynamicLight(key ^ SPILL_KEY_BIT, kind, mover, null, spill, rgb, LightShape.POINT, 0f, reach, falloff, -1, 0f, null, reach / spill));
        }
        return true;
    }

    /**
     * The look of a beam's carrier this tick and the tick before, taken once a tick as the game gives the whole look now
     * ({@code getViewVector(1)}: the head's turn now, never the previous one, and turned by a gravity mod's frame).
     */
    private Look lookOf(Entity entity) {
        Vec3 now = entity.getViewVector(1.0f);
        Look look = looks.get(entity.getId());
        if (look == null) {
            looks.put(entity.getId(), look = new Look());
            look.v0 = look.v1 = look.lag0 = look.lag1 = now;
            look.seen = ticks;
        } else if (look.seen != ticks) {
            // a carrier not seen last tick starts again from where it looks now
            boolean kept = look.seen == ticks - 1;
            look.v0 = kept ? look.v1 : now;
            look.v1 = now;
            // the lagged look follows half way a tick, as the local player's hand does (xBob, yBob)
            look.lag0 = kept ? look.lag1 : now;
            Vec3 lag = kept ? look.lag1.add(now.subtract(look.lag1).scale(0.5)) : now;
            double len = lag.length();
            look.lag1 = len < 1.0e-6 ? now : lag.scale(1.0 / len);
            look.seen = ticks;
        }
        return look;
    }

    /** The look {@code t} of the way from {@code a} to {@code b} (unit vectors), turned evenly between them. */
    private static Vec3 between(Vec3 a, Vec3 b, float t) {
        double dot = Math.max(-1.0, Math.min(1.0, a.dot(b)));
        if (dot > 0.9995) return a.lerp(b, t).normalize();
        double angle = Math.acos(dot);
        double s = Math.sin(angle);
        if (s < 1.0e-4) return t < 0.5f ? a : b;
        double wa = Math.sin((1 - t) * angle) / s, wb = Math.sin(t * angle) / s;
        return new Vec3(a.x * wa + b.x * wb, a.y * wa + b.y * wb, a.z * wa + b.z * wb);
    }

    /** Which side a laser in this slot is held on: 1 the right hand, -1 the left, 0 neither (a helmet's, a frame's). */
    private static int laserSide(Entity entity, int slot) {
        if (!(entity instanceof LivingEntity living) || (slot != 1 && slot != 2)) return 0;
        boolean right = living.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT;
        return (slot == 1) == right ? 1 : -1;
    }

    /** Whether light can start at a place: its block lets light through (a loaded chunk's block only; nothing is loaded). */
    private static boolean open(net.minecraft.world.level.Level level, Vec3 at) {
        net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(at);
        if (!level.isLoaded(pos)) return false;
        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
        return state.isAir() || !state.canOcclude();
    }

    /** A headlight's spill is a light of its own beside the beam. */
    private static final long SPILL_KEY_BIT = 1L << 61;

    /** The colour each light last had, so one fading out (its stack gone) keeps it. */
    private final Map<Long, Integer> colours = new HashMap<>();

    private static Vec3 eye(Entity entity, float pt) {
        // between the places the game draws the entity between (0.12.1): xOld, as the level renderer does, not xo, which a
        // move the server sends sets ahead, so a dropped item put right by the server lit its new place a tick before it was
        // drawn there
        Vec3 p = pt >= 1.0f ? entity.position() : !drawnPlace ? entity.getPosition(pt)
                : new Vec3(net.minecraft.util.Mth.lerp(pt, entity.xOld, entity.getX()), net.minecraft.util.Mth.lerp(pt, entity.yOld, entity.getY()),
                net.minecraft.util.Mth.lerp(pt, entity.zOld, entity.getZ()));
        if (entity instanceof ItemEntity item) {
            // a dropped item's light bobs with the item as it is drawn (0.12.1, ItemEntityRenderer's bob): it sat still at the
            // item's centre while the item rose and sank a tenth of a block either way
            double bob = itemBob ? Math.sin((item.getAge() + Math.min(1.0f, pt)) / 10.0 + item.bobOffs) * 0.1 : 0.0;
            return p.add(0, 0.25 + bob, 0);
        }
        return p.add(0, LightCalculator.lightHeight(entity), 0);
    }

    /**
     * Switches (0.12.1), read once a tick: {@code -Dlivelylighting.itemLightBob=false} keeps a dropped item's light at its
     * centre as before; {@code -Dlivelylighting.frameFades=false} steps a fading light's level once a tick as before.
     */
    private static volatile boolean itemBob = true;
    /** Switch (0.12.1): {@code -Dlivelylighting.drawnPlace=false} interpolates an entity's light from {@code xo} as before. */
    private static volatile boolean drawnPlace = true;
    private static boolean frameFades = true;
}
