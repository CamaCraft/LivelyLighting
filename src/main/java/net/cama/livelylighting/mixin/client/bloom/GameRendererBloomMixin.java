package net.cama.livelylighting.mixin.client.bloom;

import net.cama.livelylighting.client.bloom.Bloom;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Between these two the hand is drawn, over the finished level. */
@Mixin(GameRenderer.class)
public abstract class GameRendererBloomMixin {
    @Inject(method = "renderItemInHand", at = @At("HEAD"))
    private void livelylighting$handStarts(CallbackInfo ci) {
        Bloom.handStarts();
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void livelylighting$handEnds(CallbackInfo ci) {
        Bloom.handEnds();
    }
}
