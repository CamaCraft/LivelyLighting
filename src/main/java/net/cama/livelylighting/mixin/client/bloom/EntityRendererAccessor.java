package net.cama.livelylighting.mixin.client.bloom;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EntityRenderer.class)
public interface EntityRendererAccessor {
    @Invoker("getBlockLightLevel")
    int livelylighting$blockLightLevel(Entity entity, BlockPos pos);
}
