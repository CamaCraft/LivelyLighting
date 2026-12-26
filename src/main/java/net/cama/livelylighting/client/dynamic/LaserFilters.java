package net.cama.livelylighting.client.dynamic;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.BeaconBeamBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.TintedGlassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * What a see-through block does to a laser that passes it (0.12.2). The game's ray lets a beam through every block without a
 * visual shape: glass, stained glass, tinted glass and their panes. Of those, the coloured ones tint it and tinted glass dims
 * it:
 * <ul>
 *   <li>a block Colorful Lighting filters light through (its {@code light/filters.json}: every stained glass and pane, and what a
 *   pack adds) passes the beam in the light that colour leaves of it, its absorption dimming it as it dims a lamp's light;
 *   without Colorful Lighting, stained glass by its dye's colour, as a beacon's beam takes it;</li>
 *   <li>tinted glass ({@link TintedGlassBlock}, {@code #forge:glass/tinted}) is dark clear glass: the beam keeps its colour and
 *   loses 60 percent of its light per block, as one seen through sunglasses. Vanilla's tinted glass keeps all the world's light
 *   out; a beam you can see through it should still be seen, only darker;</li>
 *   <li>liquids are left alone (a beam under water stays its colour), and so is clear glass.</li>
 * </ul>
 * A beam's new colour is the glass's light multiplied by the beam's, as real glass does; where the glass lets less than a
 * third of the beam's light through (a red pointer through blue glass, which would go dark), the beam comes out a dim beam of
 * the glass's own colour instead, so the change of colour shows. Answers are kept per block state, made again after a resource
 * reload (Colorful Lighting reads its filters then). Render thread only.
 */
final class LaserFilters {
    /** What a block does to a beam: its colour (0 to 1 each, the brightest 1) and the share of the beam's light it keeps. */
    record Filter(float r, float g, float b, float keep, boolean tints) {
    }

    /** The least share of a beam's light a coloured block lets through when it changes the beam's colour. */
    static final float MIN_PASS = 0.35f;
    /** The share of the beam's light one block of tinted glass keeps. */
    static final float TINTED_KEEP = 0.4f;
    private static final Filter NONE = new Filter(1f, 1f, 1f, 1f, false);
    private static final TagKey<Block> TINTED = BlockTags.create(ResourceLocation.fromNamespaceAndPath("forge", "glass/tinted"));

    private static final Reference2ObjectOpenHashMap<BlockState, Filter> BY_STATE = new Reference2ObjectOpenHashMap<>();
    private static volatile boolean stale;

    private static boolean tried;
    @Nullable
    private static Method resolveFilter, transmittance, absorption, biomeWater;
    @Nullable
    private static Constructor<?> wrapper;
    @Nullable
    private static Field red4, green4, blue4;

    private LaserFilters() {
    }

    /** The answers are made again (a resource reload: Colorful Lighting's filters may have changed). */
    static void forget() {
        stale = true;
    }

    /** Whether this block state does anything to a beam passing it (for the look over a chunk section's palette). */
    static boolean acts(BlockState state) {
        return of(state) != NONE;
    }

    /** What this block does to a beam passing it; {@link #NONE} for nothing. */
    static Filter of(BlockState state) {
        if (stale) {
            BY_STATE.clear();
            stale = false;
        }
        Filter f = BY_STATE.get(state);
        if (f == null) {
            f = resolve(state);
            BY_STATE.put(state, f);
        }
        return f;
    }

    /**
     * What is left of a beam ({red, green, blue, share}) past a block: the glass's light times the beam's, as real glass passes
     * it, and where that leaves too little, the glass's own colour. Ultraviolet keeps its colour.
     */
    static void pass(float[] light, Filter f, boolean ultraviolet) {
        if (!f.tints() || ultraviolet) {
            light[3] *= f.keep();
            return;
        }
        float pr = light[0] * f.r(), pg = light[1] * f.g(), pb = light[2] * f.b();
        float peak = Math.max(pr, Math.max(pg, pb));
        float k = Math.min(1f, peak / MIN_PASS), over = peak > 1.0e-4f ? 1f / peak : 0f;
        light[0] = f.r() + (pr * over - f.r()) * k;
        light[1] = f.g() + (pg * over - f.g()) * k;
        light[2] = f.b() + (pb * over - f.b()) * k;
        float top = Math.max(light[0], Math.max(light[1], light[2]));
        if (top > 1.0e-4f) {
            for (int i = 0; i < 3; i++) light[i] /= top;
        }
        light[3] *= Math.max(MIN_PASS, peak) * f.keep();
    }

    static boolean none(Filter f) {
        return f == NONE;
    }

    private static Filter resolve(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof LiquidBlock || state.isAir()) return NONE;
        if (block instanceof TintedGlassBlock || state.is(TINTED)) return new Filter(1f, 1f, 1f, TINTED_KEEP, false);
        Filter cl = colorful(state);
        if (cl != null) return cl;
        if (block instanceof BeaconBeamBlock beam) {
            float[] c = beam.getColor().getTextureDiffuseColors();
            return normalised(c[0], c[1], c[2], 1f);
        }
        return NONE;
    }

    private static Filter normalised(float r, float g, float b, float keep) {
        float peak = Math.max(r, Math.max(g, b));
        if (peak <= 1.0e-3f) return new Filter(1f, 1f, 1f, keep * 0.1f, false);
        // its colour at full strength, and how dark it is besides (gray and black glass dim, white passes)
        return new Filter(r / peak, g / peak, b / peak, keep * peak, true);
    }

    /** Colorful Lighting's filter for the state, by reflection; null where it has none or isn't there. */
    @Nullable
    private static Filter colorful(BlockState state) {
        bind();
        if (resolveFilter == null) return null;
        try {
            Object filter = resolveFilter.invoke(null, wrapper == null ? state : wrapper.newInstance(state), null);
            if (filter == null) return null;
            if ((Boolean) biomeWater.invoke(filter)) return NONE;
            Object t = transmittance.invoke(filter);
            int absorb = (Integer) absorption.invoke(filter);
            float keep = absorb < 0 ? 1f : Math.max(0.1f, 1f - absorb / 15f);
            float r = red4.getInt(t) / 15f, g = green4.getInt(t) / 15f, b = blue4.getInt(t) / 15f;
            if (r >= 0.999f && g >= 0.999f && b >= 0.999f) return keep >= 0.999f ? NONE : new Filter(1f, 1f, 1f, keep, false);
            return normalised(r, g, b, keep);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static void bind() {
        if (tried) return;
        tried = true;
        if (!ModList.get().isLoaded("colorful_lighting")) return;
        try {
            Class<?> config = Class.forName("net.camacraft.colorfullighting.common.Config");
            Class<?> filter = Class.forName("net.camacraft.colorfullighting.common.Config$ColorFilter");
            Class<?> rgb4 = Class.forName("net.camacraft.colorfullighting.common.util.ColorRGB4");
            Method resolve;
            Constructor<?> wrap = null;
            try {
                resolve = config.getMethod("resolveFilter", BlockState.class, net.minecraft.nbt.CompoundTag.class);
            } catch (NoSuchMethodException e) {
                // before 2.15.0 it takes a wrapped state
                Class<?> accessor = Class.forName("net.camacraft.colorfullighting.common.accessors.BlockStateAccessor");
                resolve = config.getMethod("resolveFilter", accessor, net.minecraft.nbt.CompoundTag.class);
                wrap = Class.forName("net.camacraft.colorfullighting.accessors.BlockStateWrapper").getConstructor(BlockState.class);
            }
            transmittance = filter.getMethod("transmittance");
            absorption = filter.getMethod("absorption");
            biomeWater = filter.getMethod("biomeWater");
            red4 = rgb4.getField("red4");
            green4 = rgb4.getField("green4");
            blue4 = rgb4.getField("blue4");
            wrapper = wrap;
            resolveFilter = resolve;
        } catch (ReflectiveOperationException | LinkageError e) {
            LogUtils.getLogger().info("[LivelyLighting] Colorful Lighting's light filters can't be read ({}); lasers take stained glass's dye colour", e.toString());
            resolveFilter = null;
        }
    }

    /** The answers are made again after a resource reload (Colorful Lighting's filters) and when tags change. */
    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = net.cama.livelylighting.LivelyLighting.MODID,
            value = net.minecraftforge.api.distmarker.Dist.CLIENT, bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.MOD)
    public static final class Reloads {
        private Reloads() {
        }

        @net.minecraftforge.eventbus.api.SubscribeEvent
        public static void onReloaders(net.minecraftforge.client.event.RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> forget());
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.TagsUpdatedEvent e) -> {
                forget();
                net.cama.livelylighting.source.LaserDefs.tagsChanged();
            });
        }
    }

    /** For tests: what this block does to a beam, as {r, g, b, keep, tints (1 or 0)}. */
    static float[] describe(BlockState state) {
        Filter f = of(state);
        return new float[]{f.r(), f.g(), f.b(), f.keep(), f.tints() ? 1f : 0f};
    }

    /** For tests: the block at a place's filter, as {@link #describe}. */
    static float[] describe(net.minecraft.world.level.Level level, BlockPos pos) {
        return describe(level.getBlockState(pos));
    }
}
