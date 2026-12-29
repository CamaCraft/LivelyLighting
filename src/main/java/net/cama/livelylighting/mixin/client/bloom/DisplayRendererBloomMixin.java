package net.cama.livelylighting.mixin.client.bloom;

import net.cama.livelylighting.client.bloom.OwnLight;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A display is given a brightness to be seen well, and not to be a light. A lamp shown by one glows by what it is. */
@Mixin(DisplayRenderer.class)
public abstract class DisplayRendererBloomMixin {
    @ModifyArg(method = "render(Lnet/minecraft/world/entity/Display;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/DisplayRenderer;renderInner(Lnet/minecraft/world/entity/Display;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V"),
            require = 0)
    private int livelylighting$notItsOwn(int light) {
        return OwnLight.ofWorld(light);
    }
}
