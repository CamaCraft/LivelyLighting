package net.cama.livelylighting.mixin.client.bloom;

import com.mojang.blaze3d.systems.RenderSystem;
import net.cama.livelylighting.client.bloom.Shine;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Which texture the next draw has, by its name: what of it shines depends on that. */
@Mixin(RenderSystem.class)
public abstract class RenderSystemBloomMixin {
    @Inject(method = "_setShaderTexture(ILnet/minecraft/resources/ResourceLocation;)V", at = @At("RETURN"), require = 0)
    private static void livelylighting$textureSet(int unit, ResourceLocation name, CallbackInfo ci) {
        Shine.textureSet(unit, name);
    }
}
