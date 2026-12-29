package net.cama.livelylighting.mixin.client.bloom;

import net.cama.livelylighting.client.bloom.OwnLight;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The food on a campfire is lit up by the fire. */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherBloomMixin {
    @ModifyVariable(method = "setupAndRender", at = @At("STORE"), ordinal = 0, require = 0)
    private static int livelylighting$notItsOwn(int light) {
        return OwnLight.ofWorld(light);
    }
}
