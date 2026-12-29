package net.cama.livelylighting.mixin.client.bloom;

import com.mojang.blaze3d.vertex.PoseStack;
import net.cama.livelylighting.client.bloom.Bloom;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Between these two the level is drawn. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererBloomMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void livelylighting$levelStarts(PoseStack pose, float partialTick, long nanos, boolean outline, Camera camera, GameRenderer game,
                                            LightTexture light, Matrix4f projection, CallbackInfo ci) {
        Bloom.levelStarts(projection);
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void livelylighting$levelEnds(CallbackInfo ci) {
        Bloom.levelEnds();
    }

    /** Just before the blocks one sees through are drawn, with or without Fabulous graphics. */
    @Inject(method = "renderLevel", require = 0,
            at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=translucent"))
    private void livelylighting$seenThroughNext(CallbackInfo ci) {
        Bloom.seenThroughNext();
    }
}
