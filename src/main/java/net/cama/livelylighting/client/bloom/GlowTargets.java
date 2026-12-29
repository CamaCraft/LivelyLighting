package net.cama.livelylighting.client.bloom;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL30C;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** What the bloom draws into: a pyramid of targets, each half the size of the one before, and the first one's picture of the last frame. */
final class GlowTargets {
    /** A picture 600 high takes five levels and one 1080 high six, so the glow is as wide on either. */
    private static final int MOST_LEVELS = 7, SMALLEST_SIDE = 16;

    record Target(int framebuffer, int texture, int width, int height) {
        static Target create(int width, int height) {
            int texture = GL11C.glGenTextures();
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_LINEAR);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL12C.GL_CLAMP_TO_EDGE);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL12C.GL_CLAMP_TO_EDGE);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_BASE_LEVEL, 0);
            GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL12C.GL_TEXTURE_MAX_LEVEL, 0);
            GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL30C.GL_R11F_G11F_B10F, width, height, 0, GL11C.GL_RGB, GL11C.GL_FLOAT, (ByteBuffer) null);
            int framebuffer = GL30C.glGenFramebuffers();
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
            GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, texture, 0);
            int status = GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER);
            if (status != GL30C.GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("a bloom target of " + width + "x" + height + " is incomplete: 0x" + Integer.toHexString(status));
            }
            return new Target(framebuffer, texture, width, height);
        }

        void draw() {
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);
            GL11C.glViewport(0, 0, width, height);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        }

        void delete() {
            GL30C.glDeleteFramebuffers(framebuffer);
            GL11C.glDeleteTextures(texture);
        }
    }

    private int pictureWidth, pictureHeight;
    private final List<Target> levels = new ArrayList<>();
    private Target lastFrame;
    private boolean lastFrameKept;

    /** Makes them for a picture of this size, if they aren't. The texture bound to the first unit is lost. */
    void fit(int width, int height) {
        if (width == pictureWidth && height == pictureHeight) return;
        free();
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
        int w = width, h = height;
        while (levels.size() < MOST_LEVELS) {
            w = Math.max(1, (w + 1) / 2);
            h = Math.max(1, (h + 1) / 2);
            if (levels.size() > 1 && (w < SMALLEST_SIDE || h < SMALLEST_SIDE)) break;
            levels.add(Target.create(w, h));
        }
        lastFrame = Target.create(first().width(), first().height());
        pictureWidth = width;
        pictureHeight = height;
    }

    void free() {
        levels.forEach(Target::delete);
        levels.clear();
        if (lastFrame != null) lastFrame.delete();
        lastFrame = null;
        lastFrameKept = false;
        pictureWidth = pictureHeight = 0;
    }

    int count() {
        return levels.size();
    }

    Target level(int index) {
        return levels.get(index);
    }

    Target first() {
        return levels.get(0);
    }

    /** The first level's picture of the last frame, if there is one. */
    boolean hasLastFrame() {
        return lastFrameKept;
    }

    /** The next frame has none before it. */
    void dropLastFrame() {
        lastFrameKept = false;
    }

    int lastFrameTexture() {
        return lastFrame.texture();
    }

    void keepFirst() {
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, first().framebuffer());
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, lastFrame.framebuffer());
        GL30C.glBlitFramebuffer(0, 0, first().width(), first().height(), 0, 0, first().width(), first().height(),
                GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_NEAREST);
        lastFrameKept = true;
    }
}
