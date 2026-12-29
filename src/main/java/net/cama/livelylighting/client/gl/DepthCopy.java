package net.cama.livelylighting.client.gl;

import com.mojang.blaze3d.pipeline.RenderTarget;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL30C;

import java.nio.ByteBuffer;

/** The depth of a target as it was at one moment of the frame, in a texture of its own. */
public final class DepthCopy {
    private int framebuffer, texture;
    /** What the copy was made for: a target made anew (the window's size, a stencil switched on) takes a new copy. */
    private int source, width, height;
    private boolean stencil;

    /**
     * Copies the target's depth as it is now. The framebuffers and textures bound are left as they were.
     *
     * @throws IllegalStateException when the driver can't draw to a copy of this kind of depth
     */
    public void take(RenderTarget from) {
        int drawn = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING), read = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
        boolean scissor = GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
        try {
            if (!isOf(from)) create(from);
            if (scissor) GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, from.frameBufferId);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, framebuffer);
            GL30C.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11C.GL_DEPTH_BUFFER_BIT, GL11C.GL_NEAREST);
        } finally {
            if (scissor) GL11C.glEnable(GL11C.GL_SCISSOR_TEST);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, read);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, drawn);
        }
    }

    /** Whether the copy was taken of this target, as it is now. */
    public boolean isOf(RenderTarget target) {
        return texture != 0 && source == target.getDepthTextureId() && width == target.width && height == target.height
                && stencil == target.isStencilEnabled();
    }

    public int texture() {
        return texture;
    }

    public void free() {
        if (framebuffer != 0) GL30C.glDeleteFramebuffers(framebuffer);
        if (texture != 0) GL11C.glDeleteTextures(texture);
        framebuffer = texture = 0;
    }

    /** A depth is copied only between textures of the same format, so the copy takes the target's. */
    private void create(RenderTarget from) {
        free();
        int bound = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, from.getDepthTextureId());
        int format = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_INTERNAL_FORMAT);
        boolean withStencil = format == GL30C.GL_DEPTH32F_STENCIL8 || format == GL30C.GL_DEPTH24_STENCIL8;

        int made = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, made);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL12C.GL_CLAMP_TO_EDGE);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL12C.GL_CLAMP_TO_EDGE);
        int stencilType = format == GL30C.GL_DEPTH32F_STENCIL8 ? GL30C.GL_FLOAT_32_UNSIGNED_INT_24_8_REV : GL30C.GL_UNSIGNED_INT_24_8;
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, format, from.width, from.height, 0,
                withStencil ? GL30C.GL_DEPTH_STENCIL : GL11C.GL_DEPTH_COMPONENT, withStencil ? stencilType : GL11C.GL_FLOAT, (ByteBuffer) null);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, bound);

        framebuffer = GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
        int attachment = withStencil ? GL30C.GL_DEPTH_STENCIL_ATTACHMENT : GL30C.GL_DEPTH_ATTACHMENT;
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, attachment, GL11C.GL_TEXTURE_2D, made, 0);
        GL11C.glDrawBuffer(GL11C.GL_NONE);
        GL11C.glReadBuffer(GL11C.GL_NONE);
        int status = GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER);
        if (status != GL30C.GL_FRAMEBUFFER_COMPLETE) {
            GL11C.glDeleteTextures(made);
            throw new IllegalStateException("a copy of the depth (format 0x" + Integer.toHexString(format)
                    + ") is incomplete: 0x" + Integer.toHexString(status));
        }
        texture = made;
        source = from.getDepthTextureId();
        width = from.width;
        height = from.height;
        stencil = from.isStencilEnabled();
    }
}
