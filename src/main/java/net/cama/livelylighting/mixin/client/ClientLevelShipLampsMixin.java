package net.cama.livelylighting.mixin.client;

import net.cama.livelylighting.client.bloom.BloomEvents;
import net.cama.livelylighting.client.dynamic.ClientLights;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What the client module hears of ships' lamps (0.11.3): every chunk that comes to this client ({@code onChunkLoaded}: the
 * game calls it for each chunk it is sent, and Valkyrien Skies for each ship chunk it keeps out of the game's own chunk
 * events) and every block state that changes where either state gives light ({@code setBlocksDirty}: {@code Level.setBlock}
 * calls it for each state it changes, packets and a mod's own writes alike). A ship named by either has its lamps looked for
 * and drawn before the next frame; nothing else is done here. Both inject at the head and change nothing.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelShipLampsMixin {
    @Inject(method = "onChunkLoaded", at = @At("HEAD"))
    private void livelylighting$chunkLoaded(ChunkPos pos, CallbackInfo ci) {
        ClientLights.chunkLoaded((ClientLevel) (Object) this, pos);
    }

    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void livelylighting$lampChanged(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        BloomEvents.blockChanged(pos, oldState, newState);
        // nearly every change ends here: neither state gives light
        if (oldState.getLightEmission() == 0 && newState.getLightEmission() == 0) return;
        ClientLights.lampChanged((ClientLevel) (Object) this, pos, oldState, newState);
    }
}
