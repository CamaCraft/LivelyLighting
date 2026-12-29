package net.cama.livelylighting.mixin.client.bloom;

import net.cama.livelylighting.client.bloom.OwnLight;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An entity in full light, or on fire, is no light itself. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherBloomMixin {
    @Shadow
    public abstract <T extends Entity> EntityRenderer<? super T> getRenderer(T entity);

    @Inject(method = "getPackedLightCoords", at = @At("RETURN"), cancellable = true)
    private void livelylighting$notItsOwn(Entity entity, float partialTick, CallbackInfoReturnable<Integer> cir) {
        int light = cir.getReturnValueI(), marked = OwnLight.ofEntity(entity, getRenderer(entity), partialTick, light);
        if (marked != light) cir.setReturnValue(marked);
    }
}
