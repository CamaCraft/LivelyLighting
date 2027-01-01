package net.cama.livelylighting.client.dynamic;

import com.mojang.logging.LogUtils;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.source.BlockLightDefs;
import net.cama.livelylighting.source.Falloff;
import net.cama.livelylighting.source.LightShape;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The lamps of Create contraptions as dynamic lights on the client (0.5.0): a contraption entity's luminous blocks
 * (its block map, scanned every 60 ticks), capped per contraption ({@code max_lamps_per_ship}) and with the ships' lamps
 * over all ({@code client.lightmap_max_moving_lamps}), each moving with the contraption's render transform
 * ({@code toGlobalVector(local, partialTick)}); a lamp with a block definition or in {@code #livelylighting:headlights} is a
 * spot light along its facing turned with the contraption ({@code applyRotation}). Create is reached by reflection and is
 * optional; without it, or when its classes have changed, this stands down with one log line.
 */
final class ContraptionLamps {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int RESCAN_TICKS = 60;
    private static Class<?> entityType;
    private static MethodHandle getContraption, getBlocks, toGlobalVector, applyRotation;
    private static boolean ready, failed;

    /**
     * {@code level}: the level the block gives light at (Colorful Lighting's for it, 0.9.0); {@code absorb}: what it takes away
     * instead, or 0; {@code headlight}: a headlight's settings (0.13.0), null for any other lamp; {@code tint}: what the
     * contraption's own blocks round the lamp keep of its light ({@link #leaving}), 0xFFFFFF for all of it.
     */
    private record Lamp(BlockPos pos, BlockState state, int level, int absorb,
                        net.cama.livelylighting.headlight.HeadlightSettings headlight, int tint) {
        Lamp(BlockPos pos, BlockState state, int level, int absorb) {
            this(pos, state, level, absorb, null, 0xFFFFFF);
        }
    }

    private record Scan(long tick, List<Lamp> lamps) {}

    private final Map<Integer, Scan> scans = new HashMap<>();

    void forget() {
        scans.clear();
    }

    private static boolean bind() {
        if (ready) return true;
        if (failed || !ModList.get().isLoaded("create")) return false;
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            entityType = Class.forName("com.simibubi.create.content.contraptions.AbstractContraptionEntity");
            Class<?> contraption = Class.forName("com.simibubi.create.content.contraptions.Contraption");
            getContraption = lookup.findVirtual(entityType, "getContraption", MethodType.methodType(contraption));
            getBlocks = lookup.findVirtual(contraption, "getBlocks", MethodType.methodType(Map.class));
            toGlobalVector = lookup.findVirtual(entityType, "toGlobalVector", MethodType.methodType(Vec3.class, Vec3.class, float.class));
            applyRotation = lookup.findVirtual(entityType, "applyRotation", MethodType.methodType(Vec3.class, Vec3.class, float.class));
            ready = true;
            LOGGER.info("[LivelyLighting] Create contraptions' lamps are dynamic lights");
        } catch (Throwable t) {
            failed = true;
            LOGGER.warn("[LivelyLighting] Create is present but its contraption classes aren't as expected; contraption lamps are not lit ({})", t.toString());
        }
        return ready;
    }

    void collect(ClientLevel level, Vec3 camera, LivelyConfig config, Falloff falloff, List<DynamicLight> out) {
        if (!bind()) return;
        long now = level.getGameTime();
        for (Entity entity : level.entitiesForRendering()) {
            if (!entityType.isInstance(entity)) continue;
            Scan scan = scans.get(entity.getId());
            if (scan == null || now - scan.tick >= RESCAN_TICKS) {
                scan = new Scan(now, scan(entity, config));
                scans.put(entity.getId(), scan);
            }
            List<Lamp> lamps = scan.lamps;
            int cap = config.max_lamps_per_ship;
            if (cap > 0 && lamps.size() > cap) {
                List<Lamp> ranked = new ArrayList<>(lamps);
                ranked.sort((a, b) -> Integer.compare(b.level, a.level));
                lamps = ranked.subList(0, cap);
            }
            for (Lamp lamp : lamps) out.add(toLight(entity, lamp, falloff));
        }
        scans.keySet().removeIf(id -> level.getEntity(id) == null);
    }

    @SuppressWarnings("unchecked")
    private List<Lamp> scan(Entity entity, LivelyConfig config) {
        List<Lamp> lamps = new ArrayList<>();
        try {
            Object contraption = getContraption.invoke(entity);
            if (contraption == null) return lamps;
            Map<BlockPos, Object> blocks = (Map<BlockPos, Object>) getBlocks.invoke(contraption);
            for (Map.Entry<BlockPos, Object> e : blocks.entrySet()) {
                // vanilla's structure block info is a compile-time class (remapped by the build; by name it isn't found in production)
                BlockState state = e.getValue() instanceof net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo info ? info.state() : null;
                if (state == null) continue;
                if (state.getBlock() instanceof net.cama.livelylighting.headlight.HeadlightBlock) {
                    // a headlight (0.13.0) shines on along its beam as it was when the contraption was put together: its
                    // settings and signal are in the block's data the contraption carries
                    net.minecraft.nbt.CompoundTag data = ((net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo) e.getValue()).nbt();
                    net.cama.livelylighting.headlight.HeadlightSettings settings = net.cama.livelylighting.headlight.HeadlightSettings.load(
                            data != null && data.contains(net.cama.livelylighting.headlight.HeadlightSettings.TAG, net.minecraft.nbt.Tag.TAG_COMPOUND)
                                    ? data.getCompound(net.cama.livelylighting.headlight.HeadlightSettings.TAG) : null);
                    int hl = settings.level(data == null ? 0 : data.getInt("Power"));
                    if (hl > 0) lamps.add(new Lamp(e.getKey().immutable(), state, hl, 0, settings, 0xFFFFFF));
                    continue;
                }
                if (state.is(Blocks.LIGHT) && !config.light_blocks_are_lamps) continue;
                int absorb = LightColors.absorbOf(state);
                if (absorb != 0) {
                    lamps.add(new Lamp(e.getKey().immutable(), state, absorb >>> 24, absorb & 0xFFFFFF));
                    continue;
                }
                if (state.getLightEmission() <= 0) continue;
                int lvl = LightColors.levelOf(state);
                if (lvl > 0) lamps.add(new Lamp(e.getKey().immutable(), state, lvl, 0, null, leaving(blocks, e.getKey())));
            }
        } catch (Throwable t) {
            failed = true;
            ready = false;
            LOGGER.warn("[LivelyLighting] reading a Create contraption's blocks failed; contraption lamps stand down ({})", t.toString());
        }
        return lamps;
    }

    private static DynamicLight toLight(Entity entity, Lamp lamp, Falloff falloff) {
        Vec3 centre = Vec3.atCenterOf(lamp.pos);
        DynamicLight.Mover mover = pt -> {
            try {
                return (Vec3) toGlobalVector.invoke(entity, centre, pt);
            } catch (Throwable t) {
                return entity.position().add(centre);
            }
        };
        // every bit of the contraption and of the place (0.11.4): the low 24 bits alone gave lamps differing only along x one key
        long key = ShipLamps.UNIQUE_KEYS ? 0x3C00000000000000L | (ShipLamps.mix(entity.getId() * 0x9E3779B97F4A7C15L + lamp.pos.asLong()) & 0x00FFFFFFFFFFFFFFL)
                : ((long) entity.getId() << 24) ^ (lamp.pos.asLong() & 0xFFFFFFL) ^ 0x3C00000000000000L;
        if (lamp.headlight != null) {
            // a headlight's beam out of its lens, tilted and turned, turned with the contraption
            net.cama.livelylighting.headlight.HeadlightSettings hs = lamp.headlight;
            Vec3 local = net.cama.livelylighting.headlight.HeadlightBlock.beam(lamp.state, hs.tilt, hs.turn);
            DynamicLight.Mover dir = pt -> {
                try {
                    return (Vec3) applyRotation.invoke(entity, local, pt);
                } catch (Throwable t) {
                    return local;
                }
            };
            return new DynamicLight(key, DynamicLight.Kind.CONTRAPTION_LAMP, mover, dir, lamp.level, hs.lightColour(), LightShape.SPOT,
                    hs.coneDegrees(), hs.range(), falloff);
        }
        if (lamp.absorb != 0) {
            // a block that takes light away (0.9.0): a light that absorbs
            return new DynamicLight(key, DynamicLight.Kind.CONTRAPTION_LAMP, mover, null, lamp.level, net.cama.livelylighting.dynamiclighting.engine.LightData.ABSORB | lamp.absorb,
                    LightShape.POINT, 0f, lamp.level, Falloff.DIAMOND);
        }
        BlockLightDefs.BlockLightData def = BlockLightDefs.get(lamp.state.getBlock());
        if (def != null && def.shape() == LightShape.SPOT && def.isLit(lamp.state)) {
            Direction facing = def.directionOf(lamp.state);
            if (facing != null) {
                Vec3 local = new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());
                DynamicLight.Mover dir = pt -> {
                    try {
                        return (Vec3) applyRotation.invoke(entity, local, pt);
                    } catch (Throwable t) {
                        return local;
                    }
                };
                float range = def.range() > 0 ? def.range() : LightShape.DEFAULT_SPOT_RANGE;
                return new DynamicLight(key, DynamicLight.Kind.CONTRAPTION_LAMP, mover, dir, def.levelOf(lamp.state), def.color() >= 0 ? def.color() : LightColors.ofBlock(lamp.state), LightShape.SPOT,
                        def.coneDegrees() > 0 ? def.coneDegrees() : LightShape.DEFAULT_CONE_DEGREES, range, falloff);
            }
        }
        int level = def != null ? def.levelOf(lamp.state) : lamp.level;
        int rgb = def != null && def.color() >= 0 ? def.color() : LightColors.ofBlock(lamp.state);
        // a plain colour only: ultraviolet and a rainbow keep theirs
        if (lamp.tint != 0xFFFFFF && (rgb == -1 || rgb >>> 24 == 0)) rgb = tinted(rgb, lamp.tint);
        return new DynamicLight(key, DynamicLight.Kind.CONTRAPTION_LAMP, mover, null, level, rgb, LightShape.POINT, 0f, level, falloff);
    }

    /**
     * What the contraption's own blocks keep of a lamp's light on its way out, as 0xRRGGBB shares of 255: the mean over the
     * lamp's six sides of what the block there lets pass (stained glass its colour, nothing or a block light passes all of it;
     * a solid block is no way out and doesn't count). A beacon boxed in blue stained glass lit the ground white: the
     * contraption's blocks are not among the blocks the light is followed through, as a ship's are.
     */
    private static int leaving(Map<BlockPos, Object> blocks, BlockPos pos) {
        float r = 0f, g = 0f, b = 0f;
        int ways = 0;
        boolean tints = false;
        for (Direction side : Direction.values()) {
            BlockState beside = blocks.get(pos.relative(side)) instanceof net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo info
                    ? info.state() : null;
            if (beside != null && !beside.isAir()) {
                LaserFilters.Filter filter = LaserFilters.of(beside);
                if (filter.tints()) {
                    r += filter.r();
                    g += filter.g();
                    b += filter.b();
                    ways++;
                    tints = true;
                    continue;
                }
                if (beside.canOcclude()) continue;
            }
            r += 1f;
            g += 1f;
            b += 1f;
            ways++;
        }
        if (!tints) return 0xFFFFFF;
        return Math.round(255f * r / ways) << 16 | Math.round(255f * g / ways) << 8 | Math.round(255f * b / ways);
    }

    /** A colour with each channel's share of a tint; a lamp without a colour of its own counts as white. */
    private static int tinted(int rgb, int tint) {
        if (rgb < 0) rgb = 0xFFFFFF;
        int out = (rgb >> 16 & 0xFF) * (tint >> 16 & 0xFF) / 255 << 16 | (rgb >> 8 & 0xFF) * (tint >> 8 & 0xFF) / 255 << 8 | (rgb & 0xFF) * (tint & 0xFF) / 255;
        return out == 0 ? 0x010101 : out;
    }
}
