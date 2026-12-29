package net.cama.livelylighting.client.gl;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;

import java.nio.ByteBuffer;

/**
 * The GL state a full screen pass changes, as it was when this was made; {@link #close} puts it back. It is asked of the
 * driver and set there, past the game's own record of it, which so stays as right as it was. The units named start without
 * a sampler.
 */
public final class SavedState implements AutoCloseable {
    private static final int[] CAPABILITIES = {
            GL11C.GL_BLEND, GL11C.GL_DEPTH_TEST, GL11C.GL_CULL_FACE, GL11C.GL_SCISSOR_TEST, GL11C.GL_STENCIL_TEST
    };
    private static final ByteBuffer FOUR = BufferUtils.createByteBuffer(4);

    private final int program = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
    private final int vertexArray = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
    private final int arrayBuffer = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
    private final int drawFramebuffer = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
    private final int readFramebuffer = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
    private final int[] viewport = new int[4];
    private final boolean[] enabled = new boolean[CAPABILITIES.length];
    private final int sourceRgb = GL11C.glGetInteger(GL14C.GL_BLEND_SRC_RGB), targetRgb = GL11C.glGetInteger(GL14C.GL_BLEND_DST_RGB);
    private final int sourceAlpha = GL11C.glGetInteger(GL14C.GL_BLEND_SRC_ALPHA), targetAlpha = GL11C.glGetInteger(GL14C.GL_BLEND_DST_ALPHA);
    private final int equationRgb = GL11C.glGetInteger(GL20C.GL_BLEND_EQUATION_RGB), equationAlpha = GL11C.glGetInteger(GL20C.GL_BLEND_EQUATION_ALPHA);
    private final boolean depthMask = GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK);
    private final boolean[] colorMask = new boolean[4];
    private final int activeTexture = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
    private final int[] textures, samplers;
    private final int[] volumeUnits, volumes, volumeSamplers;

    /**
     * @param flatUnits   how many texture units, from the first on, the pass binds 2D textures to
     * @param volumeUnits the units it binds 3D textures to
     */
    public SavedState(int flatUnits, int... volumeUnits) {
        GL11C.glGetIntegerv(GL11C.GL_VIEWPORT, viewport);
        GL11C.glGetBooleanv(GL11C.GL_COLOR_WRITEMASK, FOUR);
        for (int i = 0; i < colorMask.length; i++) colorMask[i] = FOUR.get(i) != 0;
        for (int i = 0; i < CAPABILITIES.length; i++) enabled[i] = GL11C.glIsEnabled(CAPABILITIES[i]);
        textures = new int[flatUnits];
        samplers = new int[flatUnits];
        for (int unit = 0; unit < flatUnits; unit++) {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
            textures[unit] = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            samplers[unit] = GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
            GL33C.glBindSampler(unit, 0);
        }
        this.volumeUnits = volumeUnits;
        volumes = new int[volumeUnits.length];
        volumeSamplers = new int[volumeUnits.length];
        for (int i = 0; i < volumeUnits.length; i++) {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + volumeUnits[i]);
            volumes[i] = GL11C.glGetInteger(GL12C.GL_TEXTURE_BINDING_3D);
            volumeSamplers[i] = GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
            GL33C.glBindSampler(volumeUnits[i], 0);
        }
        GL13C.glActiveTexture(activeTexture);
    }

    @Override
    public void close() {
        for (int i = 0; i < volumeUnits.length; i++) {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + volumeUnits[i]);
            GL11C.glBindTexture(GL12C.GL_TEXTURE_3D, volumes[i]);
            GL33C.glBindSampler(volumeUnits[i], volumeSamplers[i]);
        }
        for (int unit = 0; unit < textures.length; unit++) {
            GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, textures[unit]);
            GL33C.glBindSampler(unit, samplers[unit]);
        }
        GL13C.glActiveTexture(activeTexture);
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, readFramebuffer);
        GL11C.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        GL11C.glColorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
        GL14C.glBlendFuncSeparate(sourceRgb, targetRgb, sourceAlpha, targetAlpha);
        GL20C.glBlendEquationSeparate(equationRgb, equationAlpha);
        GL11C.glDepthMask(depthMask);
        for (int i = 0; i < CAPABILITIES.length; i++) {
            if (enabled[i]) GL11C.glEnable(CAPABILITIES[i]);
            else GL11C.glDisable(CAPABILITIES[i]);
        }
        GL30C.glBindVertexArray(vertexArray);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, arrayBuffer);
        GL20C.glUseProgram(program);
    }
}
