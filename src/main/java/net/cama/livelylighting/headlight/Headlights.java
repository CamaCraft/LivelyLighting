package net.cama.livelylighting.headlight;

import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.LivelyLighting;
import net.camacraft.camafy.light.DynamicLightProvider;
import net.camacraft.camafy.light.DynamicLights;
import net.camacraft.camafy.light.LightSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The headlight block (0.13.0): its registration, the headlights loaded in each level, and their lights as one of Camafy's
 * {@link DynamicLightProvider}s. Lively Lighting takes them as it takes any mod's lights: the client draws each as a spot
 * light (faded in and out, held until Colorful Lighting knows where its light may go, among the nearest
 * {@code client.shader_max_lights}); with {@code gameplay_light} the server counts each beam as the world's light where it
 * falls (mob spawning, melting); in {@code server_blocks} mode the server places a light block for one in the world for the
 * players it lights for, never for one on a ship. Only headlights that are on are given, and only near a player or the
 * camera: one that is off costs nothing.
 */
public final class Headlights {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, LivelyLighting.MODID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, LivelyLighting.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, LivelyLighting.MODID);

    public static final RegistryObject<HeadlightBlock> HEADLIGHT = BLOCKS.register("headlight", () -> new HeadlightBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(0.8f).sound(SoundType.LANTERN).noOcclusion()
                    .pushReaction(PushReaction.DESTROY)));
    public static final RegistryObject<Item> HEADLIGHT_ITEM = ITEMS.register("headlight", () -> new BlockItem(HEADLIGHT.get(), new Item.Properties()));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<HeadlightBlockEntity>> BLOCK_ENTITY = BLOCK_ENTITIES.register("headlight",
            () -> BlockEntityType.Builder.of(HeadlightBlockEntity::new, HEADLIGHT.get()).build(null));

    /** Keys of headlights' lights: this tag in the top byte, {@link #SHIP_BIT} for one on a ship, the rest the place's hash. */
    private static final long TAG = 0x0D00000000000000L;
    private static final long SHIP_BIT = 0x0080000000000000L;
    private static final long LOW = 0x007FFFFFFFFFFFFFL;
    private static final long TAG_MASK = 0xFF80000000000000L;

    /** Where the client's camera is (set by the client module), for leaving out headlights too far off to be drawn. */
    @Nullable
    public static volatile Supplier<Vec3> clientCamera;

    /** The headlights loaded in each level, a fresh array at each change (read by the light provider every tick and frame). */
    private static final Map<Level, HeadlightBlockEntity[]> LOADED = Collections.synchronizedMap(new WeakHashMap<>());
    private static final HeadlightBlockEntity[] NONE = new HeadlightBlockEntity[0];

    /** Players farther than this from a headlight on a server leave it uncounted (its beam reaches 90 blocks at most). */
    private static final double SERVER_REACH = 160.0;

    private static final DynamicLightProvider PROVIDER = Headlights::collect;

    private Headlights() {}

    /** From the mod's constructor: the registries, the creative tabs, the light provider. */
    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        modBus.addListener(Headlights::tabs);
        MinecraftForge.EVENT_BUS.addListener((LevelEvent.Unload e) -> {
            if (e.getLevel() instanceof Level level) LOADED.remove(level);
        });
        DynamicLights.register(PROVIDER);
        HeadlightNet.register();
    }

    private static void tabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS || event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
            event.accept(HEADLIGHT_ITEM);
        }
    }

    // ---- the headlights of each level ------------------------------------------------------------------------------

    static void loaded(Level level, HeadlightBlockEntity be) {
        synchronized (LOADED) {
            HeadlightBlockEntity[] now = LOADED.getOrDefault(level, NONE);
            for (HeadlightBlockEntity h : now) if (h == be) return;
            HeadlightBlockEntity[] next = Arrays.copyOf(now, now.length + 1);
            next[now.length] = be;
            LOADED.put(level, next);
        }
    }

    static void unloaded(Level level, HeadlightBlockEntity be) {
        synchronized (LOADED) {
            HeadlightBlockEntity[] now = LOADED.get(level);
            if (now == null) return;
            int i = 0;
            while (i < now.length && now[i] != be) i++;
            if (i == now.length) return;
            if (now.length == 1) {
                LOADED.remove(level);
                return;
            }
            HeadlightBlockEntity[] next = new HeadlightBlockEntity[now.length - 1];
            System.arraycopy(now, 0, next, 0, i);
            System.arraycopy(now, i + 1, next, i, now.length - i - 1);
            LOADED.put(level, next);
        }
    }

    /** How many headlights a level has loaded (for tests). */
    public static int loadedCount(Level level) {
        HeadlightBlockEntity[] all = LOADED.get(level);
        return all == null ? 0 : all.length;
    }

    // ---- their lights ----------------------------------------------------------------------------------------------

    static long keyOf(BlockPos pos, boolean onShip) {
        long h = pos.asLong() * 0x9E3779B97F4A7C15L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return TAG | (onShip ? SHIP_BIT : 0L) | (h & LOW);
    }

    /** Whether a light's key is a headlight's on a ship (the server module places no light block for one). */
    public static boolean onShipKey(long key) {
        return (key & TAG_MASK) == (TAG | SHIP_BIT);
    }

    /** Whether a light's key is a headlight's. */
    public static boolean isHeadlightKey(long key) {
        return (key & 0xFF00000000000000L) == TAG;
    }

    /** The lit headlights of a level at a moment, near the camera (client) or a player (server). */
    static void collect(Level level, float partialTick, Consumer<LightSource> out) {
        HeadlightBlockEntity[] all = LOADED.get(level);
        if (all == null || all.length == 0) return;
        LivelyConfig config = LivelyConfig.get();
        if (!config.enable) return;
        Vec3 camera = null;
        double reach;
        List<? extends Player> players = null;
        if (level.isClientSide) {
            Supplier<Vec3> c = clientCamera;
            camera = c == null ? null : c.get();
            reach = config.light_cull_distance > 0 ? config.light_cull_distance : 192;
        } else {
            players = level.players();
            if (players.isEmpty()) return;
            reach = SERVER_REACH;
        }
        for (HeadlightBlockEntity be : all) {
            if (be.isRemoved() || be.lightLevel() <= 0) continue;
            LightSource light = be.light(partialTick, config);
            if (light == null) continue;
            Vec3 at = light.pos();
            if (camera != null && far(at, camera, reach)) continue;
            if (players != null) {
                boolean near = false;
                for (Player p : players) {
                    if (!p.isSpectator() && !far(at, p.position(), reach)) {
                        near = true;
                        break;
                    }
                }
                if (!near) continue;
            }
            out.accept(light);
        }
    }

    private static boolean far(Vec3 a, Vec3 b, double reach) {
        return Math.abs(a.x - b.x) > reach || Math.abs(a.y - b.y) > reach || Math.abs(a.z - b.z) > reach;
    }
}
