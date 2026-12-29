package net.cama.livelylighting.mixin.client.bloom;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import net.cama.livelylighting.client.bloom.Shine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Everything that is built for one draw alone passes here: mobs, particles, beams. */
@Mixin(BufferUploader.class)
public abstract class BufferUploaderBloomMixin {
    @Inject(method = "_drawWithShader", at = @At("HEAD"), require = 0)
    private static void livelylighting$drawn(BufferBuilder.RenderedBuffer buffer, CallbackInfo ci) {
        Shine.drawn(buffer);
    }
}
