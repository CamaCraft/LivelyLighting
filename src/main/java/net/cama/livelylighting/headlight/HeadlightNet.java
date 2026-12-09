package net.cama.livelylighting.headlight;

import net.cama.livelylighting.LivelyLighting;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The headlight's settings screen over the network (0.13.0), channel {@code livelylighting:headlight}. The server opens the
 * screen ({@code Open}) when a player clicks a headlight with an empty hand, after the game's own checks of that click (a
 * claim or a match that refuses it never gets here), and remembers which headlight that player may set. What the screen
 * sends back ({@code Set}) is the client's word: it is taken only for the headlight the server opened for that player, in the
 * level they are in, while the headlight's chunk is loaded and within reach of them (a headlight on a ship at its place in the
 * world), each value held to its range, and at most {@link #BURST} at once and then one every {@link #REFILL_TICKS} ticks.
 */
public final class HeadlightNet {
    /** Settings a player may send at once; after them one every {@link #REFILL_TICKS} ticks. */
    static final int BURST = 12;
    static final int REFILL_TICKS = 2;
    /** How long an opened screen may set its headlight (ticks): ten minutes. */
    private static final long SESSION_TICKS = 20L * 60 * 10;
    /** The farthest a player may be from the headlight they set, beyond their block reach (they may step back to look). */
    private static final double REACH_SLACK = 4.0;

    @Nullable
    private static CamafyChannel net;
    /** The client's half: opens the screen for a headlight (set by the client module). */
    @Nullable
    public static volatile Consumer<BlockPos> clientOpen;

    private record Session(ResourceKey<Level> level, BlockPos pos, long until) {}

    private static final class Bucket {
        int tokens = BURST;
        long lastTick;
    }

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Bucket> BUCKETS = new ConcurrentHashMap<>();

    private HeadlightNet() {}

    static void register() {
        net = CamafyChannel.createOptional(ResourceLocation.fromNamespaceAndPath(LivelyLighting.MODID, "headlight"), "1");
        net.clientbound(Open.class, Open::encode, Open::decode, Open::handle);
        net.serverbound(Set.class, Set::encode, Set::decode, Set::handle);
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            SESSIONS.remove(e.getEntity().getUUID());
            BUCKETS.remove(e.getEntity().getUUID());
        });
    }

    /** The server opens a headlight's screen for a player (after the game let them click it). */
    static void open(ServerPlayer player, HeadlightBlockEntity be) {
        if (net == null || !net.hasChannel(player) || player.isSpectator() || !player.mayBuild()) return;
        BlockPos pos = be.getBlockPos().immutable();
        SESSIONS.put(player.getUUID(), new Session(player.level().dimension(), pos, player.level().getGameTime() + SESSION_TICKS));
        net.toPlayer(player, new Open(pos));
    }

    /** The client sends a headlight's settings (from the screen). */
    public static void send(BlockPos pos, HeadlightSettings s, boolean clearColour) {
        if (net != null) net.toServer(new Set(pos, s.focus, s.tilt, s.turn, s.mode.ordinal(), clearColour));
    }

    /** What a client sent, checked and applied on the server thread; the reason it was refused, or null when applied. */
    @Nullable
    static String receive(ServerPlayer player, Set msg) {
        if (player.isSpectator() || !player.mayBuild()) return "may not build";
        if (!allow(player)) return "too many";
        Session session = SESSIONS.get(player.getUUID());
        ServerLevel level = player.serverLevel();
        if (session == null || !session.pos.equals(msg.pos) || session.level != level.dimension()) return "not opened";
        if (level.getGameTime() > session.until) {
            SESSIONS.remove(player.getUUID());
            return "expired";
        }
        // a loaded chunk only: never a load for a client's coordinates
        LevelChunk chunk = level.getChunkSource().getChunkNow(msg.pos.getX() >> 4, msg.pos.getZ() >> 4);
        if (chunk == null || !(chunk.getBlockEntity(msg.pos) instanceof HeadlightBlockEntity be)) return "no headlight";
        // within reach, a headlight on a ship at its place in the world
        Vec3 at = Ships.toWorld(level, Vec3.atCenterOf(msg.pos));
        double reach = player.getBlockReach() + REACH_SLACK;
        if (at == null || player.getEyePosition().distanceToSqr(at) > reach * reach) return "out of reach";
        if (!MatchPolicies.mayAlter(level, msg.pos, player)) return "refused by the match";
        HeadlightSettings next = be.settings().copy();
        next.focus = HeadlightSettings.clampFocus(msg.focus);
        next.tilt = HeadlightSettings.clampAim(msg.tilt);
        next.turn = HeadlightSettings.clampAim(msg.turn);
        next.mode = HeadlightSettings.Mode.of(msg.mode);
        if (msg.clearColour) next.colour = HeadlightSettings.NO_COLOUR;
        be.apply(next);
        be.readSignal(false);
        return null;
    }

    private static boolean allow(ServerPlayer player) {
        long now = player.level().getGameTime();
        Bucket b = BUCKETS.computeIfAbsent(player.getUUID(), id -> {
            Bucket nb = new Bucket();
            nb.lastTick = now;
            return nb;
        });
        long passed = now - b.lastTick;
        if (passed > 0) {
            long refill = passed / REFILL_TICKS;
            b.tokens = (int) Math.min(BURST, b.tokens + refill);
            if (refill > 0) b.lastTick = now - passed % REFILL_TICKS;
        } else if (passed < 0) {
            b.lastTick = now;
        }
        if (b.tokens <= 0) return false;
        b.tokens--;
        return true;
    }

    // ---- messages --------------------------------------------------------------------------------------------------

    record Open(BlockPos pos) {
        static void encode(Open msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.pos);
        }

        static Open decode(FriendlyByteBuf buf) {
            return new Open(buf.readBlockPos());
        }

        static void handle(Open msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                Consumer<BlockPos> open = clientOpen;
                if (open != null) open.accept(msg.pos);
            });
        }
    }

    record Set(BlockPos pos, int focus, int tilt, int turn, int mode, boolean clearColour) {
        static void encode(Set msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.pos);
            buf.writeByte(msg.focus);
            buf.writeByte(msg.tilt);
            buf.writeByte(msg.turn);
            buf.writeByte(msg.mode);
            buf.writeBoolean(msg.clearColour);
        }

        static Set decode(FriendlyByteBuf buf) {
            return new Set(buf.readBlockPos(), buf.readByte(), buf.readByte(), buf.readByte(), buf.readByte(), buf.readBoolean());
        }

        static void handle(Set msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleServer(ctx, player -> receive(player, msg));
        }
    }
}
