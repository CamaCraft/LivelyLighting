package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.function.BiConsumer;

/** Create's contraptions as the {@link MovingLamps} need them. Create is optional and reached by reflection. */
final class Contraptions {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Class<?> TYPE;
    private static MethodHandle contraption, blocks, transform;

    static {
        Class<?> type = null;
        if (ModList.get().isLoaded("create")) {
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                type = Class.forName("com.simibubi.create.content.contraptions.AbstractContraptionEntity");
                Class<?> contraptionType = Class.forName("com.simibubi.create.content.contraptions.Contraption");
                contraption = lookup.findVirtual(type, "getContraption", MethodType.methodType(contraptionType));
                blocks = lookup.findVirtual(contraptionType, "getBlocks", MethodType.methodType(Map.class));
                transform = lookup.findVirtual(type, "applyLocalTransforms", MethodType.methodType(void.class, PoseStack.class, float.class));
            } catch (ReflectiveOperationException | LinkageError e) {
                type = null;
                LOGGER.warn("Lamps on contraptions have no bloom with this version of Create ({})", e.toString());
            }
        }
        TYPE = type;
    }

    private Contraptions() {}

    static boolean available() {
        return TYPE != null;
    }

    static boolean is(Entity entity) {
        return TYPE != null && TYPE.isInstance(entity);
    }

    /** Hands over its blocks, each at its place on the contraption. */
    static void forEachBlock(Entity entity, BiConsumer<BlockPos, BlockState> consumer) {
        Map<?, ?> map;
        try {
            Object carried = contraption.invoke(entity);
            if (carried == null) return;
            map = (Map<?, ?>) blocks.invoke(carried);
        } catch (Throwable t) {
            return;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() instanceof BlockPos pos && entry.getValue() instanceof StructureTemplate.StructureBlockInfo info) {
                consumer.accept(pos, info.state());
            }
        }
    }

    /** From its blocks' places to where they are drawn. */
    static @Nullable Matrix4d toWorld(Entity entity, float partialTick) {
        PoseStack pose = new PoseStack();
        try {
            transform.invoke(entity, pose, partialTick);
        } catch (Throwable t) {
            return null;
        }
        return new Matrix4d().translation(Mth.lerp(partialTick, entity.xOld, entity.getX()), Mth.lerp(partialTick, entity.yOld, entity.getY()),
                Mth.lerp(partialTick, entity.zOld, entity.getZ())).mul(new Matrix4d(pose.last().pose()));
    }
}
