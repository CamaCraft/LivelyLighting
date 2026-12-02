package net.cama.livelylighting.compat.pointblank;

import com.mojang.logging.LogUtils;
import net.cama.livelylighting.client.dynamic.HeldPoses;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Where a light on a Point Blank gun is drawn (0.12.3): its beam starts at the attachment under the barrel, as the gun is drawn.
 * The gun's laser and light started at a fixed place at the hip (and, aimed, under the middle of the view), as Point Blank draws
 * its guns with its own animated renderer (GeckoLib), which the vanilla item pose ({@link HeldPoses}) doesn't see.
 *
 * <p>While the game draws a Point Blank gun in a hand ({@code ItemInHandRenderer.renderItem}, mixin
 * {@code client.ItemInHandRendererLaserMixin}) its holder is kept here; when the gun's renderer then draws a bone of an attachment
 * that is a light (an id an item definition switches, {@link PointBlankGuns#switchable}) named {@code emitter}, {@code lens} or
 * {@code head} (the pack's tactical laser and light), the pose it draws that bone with is handed to {@link HeldPoses#store} ({@code GunBones}) with the
 * middle of the bone's front (its least z: the attachments point along -z, as the gun's muzzle does). That pose carries everything
 * the gun is drawn with: the hand at its own field of view in first person, aiming down the sights, sway, recoil and reload, and in
 * third person the arm's pose and the body's turn. The gun's own bones, its scope pictures and other passes are skipped at once.
 * Point Blank's classes are reached by reflection (it is All Rights Reserved and Lively Lighting builds against none of it); the
 * hook ({@code client.PointBlankGunBonesMixin}, through {@code GunBones}, the one class that names GeckoLib's types) is a
 * {@code @Pseudo} mixin that does nothing without Point Blank.
 */
public final class GunPoses {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();

    private GunPoses() {}

    // ---- the gun being drawn in a hand (render thread) ----
    @Nullable
    private static LivingEntity holder;
    @Nullable
    private static ItemDisplayContext holderCtx;

    /** From {@code ItemInHandRenderer.renderItem}'s head: a Point Blank gun is about to be drawn in this body's hand. */
    public static void enter(LivingEntity entity, ItemStack stack, ItemDisplayContext ctx) {
        if (!PointBlankGuns.LOADED || entity == null || !HeldPoses.isWanted(entity) || !PointBlankGuns.isGun(stack)) return;
        holder = entity;
        holderCtx = ctx;
    }

    /** From {@code ItemInHandRenderer.renderItem}'s returns. */
    public static void leave() {
        holder = null;
        holderCtx = null;
    }

    /** For the debug line: who the gun drawn now was entered for. */
    static String holderName() {
        return holder == null ? "none" : holder.getId() + "/" + holderCtx;
    }

    /** Whether a bone of this name can be a light's lens: {@code emitter}, {@code lens} or {@code head}. */
    static boolean lensBone(String name) {
        return "emitter".equals(name) || "lens".equals(name) || "head".equals(name);
    }

    @Nullable
    private static ItemDisplayContext targetCtx;

    /** The hand {@link #target} found the bone drawn in. */
    @Nullable
    static ItemDisplayContext targetCtx() {
        return targetCtx;
    }

    /**
     * The body whose gun is being drawn when the bone now drawn belongs to an attachment that is a light, in Point Blank's main
     * picture; null otherwise ({@link #targetCtx} then says which hand). Called by {@code GunBones} for a bone named as a lens.
     */
    @Nullable
    static LivingEntity target() {
        if (broken) return null;
        try {
            Object context = current();
            if (context == null || !isLight((ItemStack) getItemStack.invoke(context)) || !mainPass()) return null;
            ItemDisplayContext ctx = holderCtx;
            LivingEntity body = holder;
            if (body == null) {
                // a first-person gun drawn by a way of Point Blank's own: the local player's
                ItemDisplayContext drawn = (ItemDisplayContext) getItemDisplayContext.invoke(context);
                if (drawn != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND && drawn != ItemDisplayContext.FIRST_PERSON_LEFT_HAND) return null;
                body = Minecraft.getInstance().player;
                ctx = drawn;
            }
            targetCtx = ctx;
            return ctx == null ? null : body;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            broken = true;
            LOGGER.warn("Lively Lighting: where Point Blank draws a gun's light isn't readable ({}); gun lasers start at the hip", e.toString());
            return null;
        }
    }

    // ---- the attachment being drawn: Point Blank's render context, by reflection ----
    private static boolean broken;
    private static Method current, getItemStack, getItemDisplayContext, passCurrent;

    @Nullable
    private static Object current() throws ReflectiveOperationException {
        if (current == null) {
            ClassLoader loader = GunPoses.class.getClassLoader();
            Class<?> ctx = Class.forName("com.vicmatskiv.pointblank.client.render.HierarchicalRenderContext", false, loader);
            Class<?> pass = Class.forName("com.vicmatskiv.pointblank.client.render.RenderPass", false, loader);
            getItemStack = ctx.getMethod("getItemStack");
            getItemDisplayContext = ctx.getMethod("getItemDisplayContext");
            passCurrent = pass.getMethod("current");
            current = ctx.getMethod("current");
        }
        return current.invoke(null);
    }

    /** Whether Point Blank draws its main picture now: not a scope's picture-in-picture, a see-through mask or a reticle. */
    private static boolean mainPass() throws ReflectiveOperationException {
        Object pass = passCurrent.invoke(null);
        if (!(pass instanceof Enum<?> e)) return true;
        String n = e.name();
        return !n.startsWith("PIP") && !n.startsWith("SEE_THROUGH") && !n.equals("RETICLE");
    }

    // ---- which attachments are lights ----
    private static final Map<Item, Boolean> LIGHTS = new IdentityHashMap<>();
    private static Set<String> lightIds = Set.of();

    private static boolean isLight(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Set<String> ids = PointBlankGuns.switchable();
        if (ids != lightIds) {
            lightIds = ids;
            LIGHTS.clear();
        }
        Item item = stack.getItem();
        Boolean known = LIGHTS.get(item);
        if (known == null) {
            ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
            LIGHTS.put(item, known = id != null && ids.contains(id.toString()));
        }
        return known;
    }
}
