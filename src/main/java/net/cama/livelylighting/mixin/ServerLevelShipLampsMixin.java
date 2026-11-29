package net.cama.livelylighting.mixin;

import net.cama.livelylighting.dynamiclighting.engine.LightManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The server module hears of a block that gives light changing (0.11.3, {@code onBlockStateChange}: {@code Level.setBlock}
 * calls it for each state it changes). A lamp put on a ship or taken off it has its ship's lamps looked for at the next
 * light tick instead of within 60 ticks ({@link LightManager#lampChanged}). Injects at the head and changes nothing.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelShipLampsMixin {
    @Inject(method = "onBlockStateChange", at = @At("HEAD"))
    private void livelylighting$lampChanged(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        // nearly every change ends here: neither state gives light
        if (oldState.getLightEmission() == 0 && newState.getLightEmission() == 0) return;
        LightManager.lampChanged((ServerLevel) (Object) this, pos);
    }
}
