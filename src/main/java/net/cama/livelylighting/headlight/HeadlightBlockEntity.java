package net.cama.livelylighting.headlight;

import net.cama.livelylighting.LivelyConfig;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.light.LightSource;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * A headlight's settings, its redstone signal and its light (0.13.0). The signal is kept here rather than in the block state:
 * a signal that changes its strength (a comparator, an analog lever) then changes only this, with no new block state and no
 * rebuilt chunk mesh; the state's {@code lit} changes only when the light goes on or off. The light is a Camafy
 * {@link LightSource} spot, made once while the headlight stands in the world and again at every moment asked while it rides
 * a Valkyrien Skies ship (its place and beam turned with the ship).
 */
public class HeadlightBlockEntity extends BlockEntity {
    private HeadlightSettings settings = new HeadlightSettings();
    /** The strongest redstone signal round it, 0 to 15. */
    private int power;

    /** The light while in the world (not on a ship), made at the first question after a change; null for none yet. */
    @Nullable
    private LightSource still;
    private boolean stillMade;
    /** The ship it rides (a shipyard block stays on its ship); null in the world, or while its ship isn't known yet. */
    @Nullable
    private ShipRef ship;
    /** Whether it stands in a ship's shipyard: -1 not asked yet, 0 no, 1 yes. */
    private int yard = -1;
    private long key;

    public HeadlightBlockEntity(BlockPos pos, BlockState state) {
        super(Headlights.BLOCK_ENTITY.get(), pos, state);
    }

    public HeadlightSettings settings() {
        return settings;
    }

    public int power() {
        return power;
    }

    /** The light's level now, 0 for off. */
    public int lightLevel() {
        return settings.level(power);
    }

    // ---- changes ---------------------------------------------------------------------------------------------------

    /** New settings (server): stored, sent to the clients, the light made again. */
    public void apply(HeadlightSettings next) {
        settings = next;
        changed(true);
    }

    /**
     * Reads the strongest signal round it (server) and, when it or whether the light is on changed, tells the clients.
     * {@code always} tells them in any case (a headlight just placed with an item's settings).
     */
    void readSignal(boolean always) {
        if (level == null || level.isClientSide) return;
        int now = level.getBestNeighborSignal(worldPosition);
        BlockState state = getBlockState();
        boolean shown = state.hasProperty(HeadlightBlock.LIT) && state.getValue(HeadlightBlock.LIT);
        if (now == power && shown == settings.level(now) > 0 && !always) return;
        power = now;
        changed(true);
    }

    private void changed(boolean send) {
        forgetLight();
        setChanged();
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        boolean lit = lightLevel() > 0;
        if (state.hasProperty(HeadlightBlock.LIT) && state.getValue(HeadlightBlock.LIT) != lit) {
            // the lens's look: the one block change the light's switching makes
            level.setBlock(worldPosition, state.setValue(HeadlightBlock.LIT, lit), Block.UPDATE_CLIENTS);
        }
        if (send) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    void forgetLight() {
        still = null;
        stillMade = false;
    }

    // ---- saving and sending ----------------------------------------------------------------------------------------

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        CompoundTag s = settings.save();
        if (s != null) tag.put(HeadlightSettings.TAG, s);
        if (power != 0) tag.putByte("Power", (byte) power);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        settings = HeadlightSettings.load(tag.contains(HeadlightSettings.TAG, Tag.TAG_COMPOUND) ? tag.getCompound(HeadlightSettings.TAG) : null);
        power = Math.max(0, Math.min(15, tag.getInt("Power")));
        forgetLight();
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket packet) {
        int lens = settings.lensColour();
        CompoundTag tag = packet.getTag();
        load(tag == null ? new CompoundTag() : tag);
        // the lens is tinted in the chunk's mesh: a new colour is drawn when the mesh is made again
        if (level != null && level.isClientSide && settings.lensColour() != lens) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE);
        }
    }

    // ---- loaded and unloaded ---------------------------------------------------------------------------------------

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) Headlights.loaded(level, this);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) Headlights.unloaded(level, this);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level != null) Headlights.unloaded(level, this);
    }

    // ---- the light -------------------------------------------------------------------------------------------------

    /**
     * The ship this headlight rides, or null in the world. Looked up until found (a client may hear of a ship's chunk before
     * the ship), then kept: a shipyard block stays on its ship.
     */
    @Nullable
    ShipRef ship() {
        if (level == null) return null;
        if (yard < 0) yard = Ships.available() && Ships.inShipyard(level, worldPosition) ? 1 : 0;
        if (yard == 1 && ship == null) ship = Ships.managing(level, worldPosition);
        return ship;
    }

    /** Whether it stands in a ship's shipyard (its light then moves with the ship). */
    boolean onShip() {
        ship();
        return yard == 1;
    }

    long key() {
        if (key == 0L) key = Headlights.keyOf(worldPosition, onShip());
        return key;
    }

    /**
     * Its light at a moment ({@code partialTick} 1 for the tick, else the frame's moment on the client), or null when off or
     * its ship can't be placed. A world headlight's is made once and kept until something changes.
     */
    @Nullable
    public LightSource light(float partialTick, LivelyConfig config) {
        int lvl = lightLevel();
        if (lvl <= 0 || level == null) return null;
        ShipRef on = ship();
        if (on == null) {
            // in a shipyard whose ship isn't known yet: nowhere to shine from
            if (yard == 1) return null;
            if (!stillMade) {
                stillMade = true;
                BlockState state = getBlockState();
                if (!(state.getBlock() instanceof HeadlightBlock)) return null;
                Vec3 dir = HeadlightBlock.beam(state, settings.tilt, settings.turn);
                still = LightSource.spot(key(), HeadlightBlock.lens(worldPosition, state), dir, settings.coneDegrees(), settings.range(), lvl)
                        .color(settings.lightColour());
            }
            return still;
        }
        BlockState state = getBlockState();
        if (!(state.getBlock() instanceof HeadlightBlock)) return null;
        ShipRef.Pose pose = level.isClientSide && partialTick < 1.0f ? ShipRef.Pose.RENDER : ShipRef.Pose.TICK;
        Vec3 at = on.toWorld(HeadlightBlock.lens(worldPosition, state), pose);
        Quaterniond turn = on.rotation(pose);
        if (at == null || turn == null) return null;
        Vec3 local = HeadlightBlock.beam(state, settings.tilt, settings.turn);
        Vector3d d = turn.transform(new Vector3d(local.x, local.y, local.z));
        float range = net.cama.livelylighting.source.ShipLampScale.spotRange(settings.range(),
                net.cama.livelylighting.source.ShipLampScale.of(on, config));
        return LightSource.spot(key(), at, new Vec3(d.x, d.y, d.z), settings.coneDegrees(), range, lvl).color(settings.lightColour());
    }
}
