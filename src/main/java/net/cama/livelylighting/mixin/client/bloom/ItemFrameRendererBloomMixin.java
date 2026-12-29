package net.cama.livelylighting.mixin.client.bloom;

import net.cama.livelylighting.client.bloom.OwnLight;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What a glow item frame holds is lit up by the frame. */
@Mixin(ItemFrameRenderer.class)
public abstract class ItemFrameRendererBloomMixin {
    @Inject(method = "getLightVal", at = @At("RETURN"), cancellable = true, require = 0)
    private void livelylighting$notItsOwn(CallbackInfoReturnable<Integer> cir) {
        int light = cir.getReturnValueI(), marked = OwnLight.ofWorld(light);
        if (marked != light) cir.setReturnValue(marked);
    }
}
