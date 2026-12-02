package net.cama.livelylighting.source;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.cama.livelylighting.LivelyConfig;
import net.cama.livelylighting.LivelyLighting;
import net.cama.livelylighting.dynamiclighting.engine.LightCalculator;
import net.cama.livelylighting.dynamiclighting.engine.LightData;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEquipmentChangeEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * Lasers seen from afar (0.12.2): a client draws a laser only for a holder it knows, and it knows only the bodies within the
 * server's entity range (a few chunks less than the view distance for players), so a beam pointed across the land vanished
 * for everyone past that. The server knows every holder: every {@code far_laser_interval} ticks it looks at what each player
 * holds (and at the few other bodies seen taking a laser into a hand: armor stands, mobs, NPCs), and tells each player with
 * the mod whose view a lit beam passes within {@code far_laser_view} blocks where it starts and points, the nearest
 * {@code far_lasers_per_player}, as one message of a few dozen bytes per laser. A holder that hasn't moved or turned is told
 * again only every 100 ticks; a laser put out, gone out of reach or out of the list is told gone. The client draws them from
 * there ({@code client.dynamic.FarLaserBeams}), leaving any holder it sees itself to its own laser. Nothing is looked at
 * further or sent while nobody holds a lit laser. Channel {@code livelylighting:far_lasers}, clientbound only, optional on
 * both sides.
 */
@Mod.EventBusSubscriber(modid = LivelyLighting.MODID)
public final class FarLasers {
    /** Players nearer the holder than this always know it. */
    private static final double NEAR = 24.0;
    /** A holder not moved or turned is told again after this many ticks. */
    private static final int REFRESH = 100;

    @Nullable
    private static CamafyChannel channel;
    /** Bodies other than players seen taking a lit laser into a hand, until they no longer hold one. */
    private static final Set<LivingEntity> OTHERS = Collections.newSetFromMap(new WeakHashMap<>());
    /** What each player was last told, by holder id. */
    private static final Map<UUID, Int2ObjectOpenHashMap<Told>> TOLD = new HashMap<>();
    private static int ticks;
    /** For tests: scans, messages and lasers sent, nanoseconds spent. */
    public static long scans, messages, entries, nanos;

    private FarLasers() {
    }

    /** Registers the channel (common setup, from {@link LivelyLighting}'s mod bus listener). */
    @Mod.EventBusSubscriber(modid = LivelyLighting.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {
        }

        @SubscribeEvent
        public static void onSetup(FMLCommonSetupEvent event) {
            event.enqueueWork(FarLasers::register);
        }
    }

    private static void register() {
        if (channel != null) return;
        channel = CamafyChannel.createOptional(ResourceLocation.fromNamespaceAndPath(LivelyLighting.MODID, "far_lasers"), "1");
        channel.clientbound(Batch.class, Batch::encode, Batch::decode, Batch::handle);
    }

    /** One far laser as told: its holder, where the beam starts, which way it points, its colour, length and level. */
    public record Entry(int holder, double x, double y, double z, float dx, float dy, float dz, int rgb, float range, int level) {
    }

    /** What changed for one player: lasers to draw (new or moved) and holders whose laser is gone; how often it is told. */
    public record Batch(int interval, List<Entry> entries, int[] gone) {
        static void encode(Batch msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.interval);
            buf.writeVarInt(msg.entries.size());
            for (Entry e : msg.entries) {
                buf.writeVarInt(e.holder);
                buf.writeDouble(e.x);
                buf.writeDouble(e.y);
                buf.writeDouble(e.z);
                buf.writeFloat(e.dx);
                buf.writeFloat(e.dy);
                buf.writeFloat(e.dz);
                buf.writeInt(e.rgb);
                buf.writeFloat(e.range);
                buf.writeByte(e.level);
            }
            buf.writeVarInt(msg.gone.length);
            for (int id : msg.gone) buf.writeVarInt(id);
        }

        static Batch decode(FriendlyByteBuf buf) {
            int interval = buf.readVarInt();
            int n = Math.min(256, buf.readVarInt());
            List<Entry> entries = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                entries.add(new Entry(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
                        buf.readFloat(), buf.readInt(), buf.readFloat(), buf.readByte()));
            }
            int g = Math.min(4096, buf.readVarInt());
            int[] gone = new int[g];
            for (int i = 0; i < g; i++) gone[i] = buf.readVarInt();
            return new Batch(interval, entries, gone);
        }

        static void handle(Batch msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.cama.livelylighting.client.dynamic.FarLaserBeams.receive(msg));
        }
    }

    /** What a player was last told of one holder. */
    private static final class Told {
        double x, y, z, dx, dy, dz;
        int rgb;
        long at;
    }

    /** A lit laser in a hand this scan. */
    private record Holder(LivingEntity entity, Entry entry, Vec3 eye, Vec3 dir) {
    }

    @SubscribeEvent
    public static void onEquipment(LivingEquipmentChangeEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity instanceof Player || entity.level().isClientSide) return;
        if (event.getSlot() != EquipmentSlot.MAINHAND && event.getSlot() != EquipmentSlot.OFFHAND) return;
        if (!LivelyConfig.get().far_lasers) return;
        if (laser(event.getTo(), entity, entity.level()) != null) OTHERS.add(entity);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        TOLD.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || channel == null) return;
        LivelyConfig config = LivelyConfig.get();
        if (!config.far_lasers) {
            if (!TOLD.isEmpty()) TOLD.clear();
            return;
        }
        int interval = Math.max(1, Math.min(40, config.far_laser_interval));
        if (++ticks % interval != 0) return;
        MinecraftServer server = event.getServer();
        long t0 = System.nanoTime();
        scans++;
        for (ServerLevel level : server.getAllLevels()) {
            List<ServerPlayer> players = level.players();
            if (players.isEmpty()) continue;
            List<Holder> holders = holders(level, players, config);
            if (holders.isEmpty() && !toldAny(players)) continue;
            tell(level, players, holders, config, interval);
        }
        if (TOLD.size() > 4 * Math.max(1, server.getPlayerCount())) TOLD.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        nanos += System.nanoTime() - t0;
    }

    private static boolean toldAny(List<ServerPlayer> players) {
        if (TOLD.isEmpty()) return false;
        for (ServerPlayer p : players) {
            Int2ObjectOpenHashMap<Told> told = TOLD.get(p.getUUID());
            if (told != null && !told.isEmpty()) return true;
        }
        return false;
    }

    /** Every lit laser held in this level: players' hands, and the other bodies seen taking one. */
    private static List<Holder> holders(ServerLevel level, List<ServerPlayer> players, LivelyConfig config) {
        List<Holder> out = null;
        for (ServerPlayer p : players) {
            if (p.isSpectator()) continue;
            out = add(out, p, InteractionHand.MAIN_HAND, level);
            out = add(out, p, InteractionHand.OFF_HAND, level);
        }
        if (!OTHERS.isEmpty()) {
            for (java.util.Iterator<LivingEntity> it = OTHERS.iterator(); it.hasNext(); ) {
                LivingEntity e = it.next();
                if (e.isRemoved()) {
                    it.remove();
                    continue;
                }
                if (e.level() != level) continue;
                int before = out == null ? 0 : out.size();
                out = add(out, e, InteractionHand.MAIN_HAND, level);
                out = add(out, e, InteractionHand.OFF_HAND, level);
                if ((out == null ? 0 : out.size()) == before) it.remove();
            }
        }
        return out == null ? List.of() : out;
    }

    @Nullable
    private static List<Holder> add(@Nullable List<Holder> out, LivingEntity entity, InteractionHand hand, Level level) {
        ItemStack stack = entity.getItemInHand(hand);
        if (stack.isEmpty()) return out;
        LightData data = laser(stack, entity, level);
        if (data == null) return out;
        boolean right = (hand == InteractionHand.MAIN_HAND) == (entity.getMainArm() == HumanoidArm.RIGHT);
        Vec3 eye, dir;
        if (entity instanceof ArmorStand stand) {
            eye = ArmorStandAim.hand(stand, right, 1.0f);
            dir = ArmorStandAim.direction(stand, right, 1.0f);
        } else {
            eye = entity.getEyePosition();
            dir = entity.getViewVector(1.0f);
        }
        if (Ships.available()) {
            ShipRef ship = Ships.managing(entity);
            if (ship != null) {
                Vec3 w = ship.toWorld(eye);
                if (w != null) eye = w;
                // a stand's aim is the ship's; a player's look is already the world's, as the client takes it
                if (!(entity instanceof Player)) {
                    Vec3 wd = ship.dirToWorld(dir);
                    if (wd != null) dir = wd;
                }
            }
        }
        if (!Double.isFinite(eye.x + eye.y + eye.z + dir.x + dir.y + dir.z) || dir.lengthSqr() < 1.0e-8) return out;
        dir = dir.normalize();
        float range = data.range > 0 ? data.range : LightShape.DEFAULT_LASER_RANGE;
        Entry entry = new Entry(entity.getId(), eye.x, eye.y, eye.z, (float) dir.x, (float) dir.y, (float) dir.z, data.color, range,
                Math.max(1, Math.min(15, Math.round(data.level))));
        if (out == null) out = new ArrayList<>(4);
        out.add(new Holder(entity, entry, eye, dir));
        return out;
    }

    /** A stack's laser definition while it is lit, or null (a light that absorbs too; the gate leaves those to clients). */
    @Nullable
    private static LightData laser(ItemStack stack, LivingEntity entity, Level level) {
        if (stack.isEmpty()) return null;
        LightCalculator.absorbers(true);
        try {
            LightData data = LightCalculator.getItemLightLevel(stack, entity, level, LivelyConfig.get());
            return data.level > 0 && data.shape == LightShape.LASER ? data : null;
        } finally {
            LightCalculator.absorbers(false);
        }
    }

    /** Tells each player of the level what changed among the far lasers that concern them. */
    private static void tell(ServerLevel level, List<ServerPlayer> players, List<Holder> holders, LivelyConfig config, int interval) {
        double view = Math.max(16, Math.min(2048, config.far_laser_view));
        int most = Math.max(0, Math.min(64, config.far_lasers_per_player));
        long now = level.getServer().getTickCount();
        for (ServerPlayer p : players) {
            if (!channel.hasChannel(p)) continue;
            Vec3 at = p.getEyePosition();
            List<Holder> near = null;
            for (Holder h : holders) {
                if (h.entity == p) continue;
                if (h.eye.distanceToSqr(at) < NEAR * NEAR) continue;
                // a vanished holder's beam would give them away
                if (h.entity instanceof ServerPlayer holder && !canSee(p, holder)) continue;
                if (distanceToBeam(at, h.eye, h.dir, h.entry.range()) > view) continue;
                if (near == null) near = new ArrayList<>(4);
                near.add(h);
            }
            if (near != null && near.size() > most) {
                near.sort((a, b) -> Double.compare(a.eye.distanceToSqr(at), b.eye.distanceToSqr(at)));
                near = near.subList(0, most);
            }
            Int2ObjectOpenHashMap<Told> told = TOLD.get(p.getUUID());
            if (told == null && near == null) continue;
            if (told == null) TOLD.put(p.getUUID(), told = new Int2ObjectOpenHashMap<>());
            List<Entry> send = null;
            it.unimi.dsi.fastutil.ints.IntOpenHashSet kept = new it.unimi.dsi.fastutil.ints.IntOpenHashSet();
            if (near != null) {
                for (Holder h : near) {
                    Entry e = h.entry;
                    kept.add(e.holder());
                    Told t = told.get(e.holder());
                    boolean same = t != null && now - t.at < REFRESH && t.rgb == e.rgb()
                            && sq(t.x - e.x()) + sq(t.y - e.y()) + sq(t.z - e.z()) < 0.05 * 0.05
                            && t.dx * e.dx() + t.dy * e.dy() + t.dz * e.dz() > 0.99999;
                    if (same) continue;
                    if (t == null) told.put(e.holder(), t = new Told());
                    t.x = e.x();
                    t.y = e.y();
                    t.z = e.z();
                    t.dx = e.dx();
                    t.dy = e.dy();
                    t.dz = e.dz();
                    t.rgb = e.rgb();
                    t.at = now;
                    if (send == null) send = new ArrayList<>(4);
                    send.add(e);
                }
            }
            IntArrayList gone = null;
            for (Int2ObjectMap.Entry<Told> e : told.int2ObjectEntrySet()) {
                if (kept.contains(e.getIntKey())) continue;
                if (gone == null) gone = new IntArrayList();
                gone.add(e.getIntKey());
            }
            if (gone != null) for (int id : gone) told.remove(id);
            if (send == null && gone == null) continue;
            channel.toPlayer(p, new Batch(interval, send == null ? List.of() : send, gone == null ? new int[0] : gone.toIntArray()));
            messages++;
            entries += send == null ? 0 : send.size();
        }
    }

    private static java.lang.invoke.MethodHandle vanishCanSee;
    private static boolean vanishTried;

    /** Whether {@code viewer} may see {@code target} by Camafy's vanish (0.1.134 and newer; anyone may without it). */
    private static boolean canSee(ServerPlayer viewer, ServerPlayer target) {
        if (!vanishTried) {
            vanishTried = true;
            try {
                vanishCanSee = java.lang.invoke.MethodHandles.publicLookup().findStatic(Class.forName("net.camacraft.camafy.social.Vanish"),
                        "canSee", java.lang.invoke.MethodType.methodType(boolean.class, ServerPlayer.class, UUID.class));
            } catch (ReflectiveOperationException | LinkageError e) {
                vanishCanSee = null;
            }
        }
        if (vanishCanSee == null) return true;
        try {
            return (boolean) vanishCanSee.invoke(viewer, target.getUUID());
        } catch (Throwable t) {
            return true;
        }
    }

    private static double sq(double v) {
        return v * v;
    }

    /** The distance from a point to the beam from {@code eye} along the unit {@code dir}, {@code range} long. */
    static double distanceToBeam(Vec3 p, Vec3 eye, Vec3 dir, double range) {
        double px = p.x - eye.x, py = p.y - eye.y, pz = p.z - eye.z;
        double t = Math.max(0.0, Math.min(range, px * dir.x + py * dir.y + pz * dir.z));
        double cx = px - dir.x * t, cy = py - dir.y * t, cz = pz - dir.z * t;
        return Math.sqrt(cx * cx + cy * cy + cz * cz);
    }

    /** For tests: how many bodies other than players are kept as laser holders. */
    public static int others() {
        return OTHERS.size();
    }
}
