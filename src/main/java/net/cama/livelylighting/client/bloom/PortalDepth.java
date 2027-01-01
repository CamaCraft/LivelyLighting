package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import net.cama.livelylighting.client.gl.DepthCopy;
import net.cama.livelylighting.client.gl.SavedState;
import net.cama.livelylighting.client.gl.ShaderProgram;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL30C;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Where the land behind Immersive Portals' portals lies in the picture. That land is drawn inside the level its portal stands
 * in, and when it is done the portal's own flat depth is written over it: the finished picture's depth says nothing of a lamp
 * behind a portal. So as soon as such land is drawn, its depth is kept here with its portal's number, for the pixels that
 * show it. Those are the ones Immersive Portals has marked in the picture's stencil. The depth of its solid world is kept
 * beside it, from before its glass and water were drawn: a lamp behind those glows as one behind a window on this side does.
 *
 * <p>Costs two copies of the depth and one pass for each portal in sight that has lamps behind it, and nothing without one.
 * What it holds on the graphics card is given back when no such portal was in sight for a while.
 */
final class PortalDepth {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SHADERS = "/assets/livelylighting/shaders/bloom/";
    private static final int DEPTH_UNIT = 0, SOLID_DEPTH_UNIT = 1;
    /** Frames without a portal's land after which the textures are given back. */
    private static final int IDLE_FRAMES = 600;
    /** What Immersive Portals marks the pixels of a portal with that is seen from the level itself. */
    private static final int FIRST_LAYER = 1;
    private static final float[] NOTHING = new float[4];

    private static final DepthCopy drawn = new DepthCopy(), solid = new DepthCopy();
    /** Whether {@link #solid} is of the land that is being drawn now. */
    private static boolean solidTaken;
    private static int idle;
    private static ShaderProgram keep;
    private static int noVertices, framebuffer, texture;
    /** What the texture was made for, and whether that has a stencil: without one there is nothing to keep. */
    private static int source, width, height;
    private static boolean marked;
    private static boolean any, failed;

    private PortalDepth() {}

    static void frameStarts() {
        if (any) idle = 0;
        else if (texture != 0 && ++idle > IDLE_FRAMES) free();
        any = solidTaken = false;
    }

    /** Whether any such land was drawn in this frame. */
    static boolean any() {
        return any;
    }

    /**
     * The depth in its red, the portal's number in its green and the depth of the solid world there in its blue (0 when that
     * isn't known); nothing where no portal's land is shown.
     */
    static int texture() {
        return texture;
    }

    /** The solid world of the land behind a portal is drawn, and nothing yet of what is seen through there. */
    static void solidDrawn(RenderTarget picture) {
        solidTaken = false;
        if (failed || picture.getDepthTextureId() <= 0 || isKnown(picture) && !marked) return;
        try {
            solid.take(picture);
            solidTaken = true;
        } catch (RuntimeException e) {
            failed = true;
            LOGGER.warn("The bloom can't copy the depth of what a portal shows: lamps seen through portals have no glow", e);
        }
    }

    private static boolean isKnown(RenderTarget picture) {
        return source == picture.getDepthTextureId() && width == picture.width && height == picture.height;
    }

    /** The land behind a portal is drawn and the picture's depth is still its own: keeps it under the portal's number. */
    static void take(RenderTarget picture, int number) {
        boolean withSolid = solidTaken && solid.isOf(picture);
        solidTaken = false;
        if (failed || picture.getDepthTextureId() <= 0) return;
        boolean known = isKnown(picture);
        if (known && !marked) return;
        int function = GL11C.glGetInteger(GL11C.GL_STENCIL_FUNC), reference = GL11C.glGetInteger(GL11C.GL_STENCIL_REF);
        int mask = GL11C.glGetInteger(GL11C.GL_STENCIL_VALUE_MASK), fail = GL11C.glGetInteger(GL11C.GL_STENCIL_FAIL);
        int depthFail = GL11C.glGetInteger(GL11C.GL_STENCIL_PASS_DEPTH_FAIL), pass = GL11C.glGetInteger(GL11C.GL_STENCIL_PASS_DEPTH_PASS);
        try (SavedState ignored = new SavedState(SOLID_DEPTH_UNIT + 1)) {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + DEPTH_UNIT);
            if (!known) create(picture);
            if (!marked) return;
            drawn.take(picture);
            if (keep == null) {
                keep = new ShaderProgram(SHADERS + "fullscreen.vsh", SHADERS + "portal_depth.fsh");
                noVertices = GL30C.glGenVertexArrays();
            }
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
            GL11C.glViewport(0, 0, width, height);
            GL11C.glDisable(GL11C.GL_BLEND);
            GL11C.glDisable(GL11C.GL_DEPTH_TEST);
            GL11C.glDisable(GL11C.GL_CULL_FACE);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL11C.glDepthMask(false);
            GL11C.glColorMask(true, true, true, true);
            if (!any) GL30C.glClearBufferfv(GL11C.GL_COLOR, 0, NOTHING);
            GL11C.glEnable(GL11C.GL_STENCIL_TEST);
            GL11C.glStencilFunc(GL11C.GL_EQUAL, FIRST_LAYER, 0xFF);
            GL11C.glStencilOp(GL11C.GL_KEEP, GL11C.GL_KEEP, GL11C.GL_KEEP);
            GL30C.glBindVertexArray(noVertices);
            keep.use();
            keep.set("u_Depth", DEPTH_UNIT);
            keep.set("u_Number", (float) number);
            keep.set("u_SolidDepth", SOLID_DEPTH_UNIT);
            keep.set("u_Solid", withSolid ? 1 : 0);
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + SOLID_DEPTH_UNIT);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, withSolid ? solid.texture() : 0);
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + DEPTH_UNIT);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, drawn.texture());
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
            any = true;
        } catch (IOException | RuntimeException e) {
            failed = true;
            LOGGER.warn("The bloom can't keep the depth of what a portal shows: lamps seen through portals have no glow", e);
        } finally {
            GL11C.glStencilFunc(function, reference, mask);
            GL11C.glStencilOp(fail, depthFail, pass);
        }
    }

    static void free() {
        drawn.free();
        solid.free();
        idle = 0;
        if (framebuffer != 0) GL30C.glDeleteFramebuffers(framebuffer);
        if (texture != 0) GL11C.glDeleteTextures(texture);
        framebuffer = texture = source = 0;
        any = false;
    }

    /** A target of its own for the depths, with the picture's stencil: the pass is drawn only where that is marked. */
    private static void create(RenderTarget picture) {
        if (framebuffer != 0) GL30C.glDeleteFramebuffers(framebuffer);
        if (texture != 0) GL11C.glDeleteTextures(texture);
        framebuffer = texture = 0;
        any = false;
        source = picture.getDepthTextureId();
        width = picture.width;
        height = picture.height;

        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, source);
        int format = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_INTERNAL_FORMAT);
        marked = format == GL30C.GL_DEPTH32F_STENCIL8 || format == GL30C.GL_DEPTH24_STENCIL8;
        if (!marked) return;
        int made = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, made);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL12C.GL_CLAMP_TO_EDGE);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL12C.GL_CLAMP_TO_EDGE);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_RGBA32F, picture.width, picture.height, 0, GL11C.GL_RGBA, GL11C.GL_FLOAT, (ByteBuffer) null);

        int target = GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, target);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, made, 0);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_DEPTH_STENCIL_ATTACHMENT, GL11C.GL_TEXTURE_2D, picture.getDepthTextureId(), 0);
        int status = GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER);
        if (status != GL30C.GL_FRAMEBUFFER_COMPLETE) {
            GL30C.glDeleteFramebuffers(target);
            GL11C.glDeleteTextures(made);
            throw new IllegalStateException("a target with the picture's stencil is incomplete: 0x" + Integer.toHexString(status));
        }
        framebuffer = target;
        texture = made;
    }
}
