package net.cama.livelylighting.mixin.client.bloom;

import net.cama.livelylighting.client.bloom.Shine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** AsyncParticles keeps most particles on the graphics card and draws them from there, past everything the game draws with. */
@Pseudo
@Mixin(targets = {"forge.fun.qu_an.minecraft.asyncparticles.client.core.particle.gpu_acceleration.opengl.GlTfParticleRenderer",
        "fun.qu_an.minecraft.asyncparticles.client.core.particle.gpu_acceleration.opengl.GlTfParticleRenderer"}, remap = false)
public abstract class AsyncParticlesBloomMixin {
    @ModifyArg(method = "render", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL32C;glDrawRangeElementsBaseVertex(IIIIIJI)V"), index = 3, require = 0)
    private int livelylighting$drawn(int mode, int first, int last, int count, int type, long indices, int firstCorner) {
        Shine.storedDrawn(count, firstCorner);
        return count;
    }
}
