package net.cama.livelylighting.client.gl;

import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL20C;

import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** A shader program out of the jar. Uniforms are set by name, on the program in use; one the shader does without is ignored. */
public final class ShaderProgram {
    private static final FloatBuffer FLOATS = BufferUtils.createFloatBuffer(256);

    private final int id;
    private final Map<String, Integer> locations = new HashMap<>();

    /** @throws IllegalStateException when it does not compile */
    public ShaderProgram(String vertexPath, String fragmentPath) throws IOException {
        int vertex = compile(GL20C.GL_VERTEX_SHADER, vertexPath);
        int fragment = compile(GL20C.GL_FRAGMENT_SHADER, fragmentPath);
        id = GL20C.glCreateProgram();
        GL20C.glAttachShader(id, vertex);
        GL20C.glAttachShader(id, fragment);
        GL20C.glLinkProgram(id);
        GL20C.glDeleteShader(vertex);
        GL20C.glDeleteShader(fragment);
        if (GL20C.glGetProgrami(id, GL20C.GL_LINK_STATUS) == 0) {
            throw new IllegalStateException(fragmentPath + ": " + GL20C.glGetProgramInfoLog(id));
        }
    }

    private static int compile(int type, String path) throws IOException {
        int shader = GL20C.glCreateShader(type);
        try (InputStream in = ShaderProgram.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("missing " + path);
            GL20C.glShaderSource(shader, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        GL20C.glCompileShader(shader);
        if (GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException(path + ": " + GL20C.glGetShaderInfoLog(shader));
        }
        return shader;
    }

    public void use() {
        GL20C.glUseProgram(id);
    }

    public void set(String uniform, int value) {
        GL20C.glUniform1i(location(uniform), value);
    }

    public void set(String uniform, int x, int y) {
        GL20C.glUniform2i(location(uniform), x, y);
    }

    public void set(String uniform, float value) {
        GL20C.glUniform1f(location(uniform), value);
    }

    public void set(String uniform, float x, float y) {
        GL20C.glUniform2f(location(uniform), x, y);
    }

    public void set(String uniform, double x, double y, double z) {
        GL20C.glUniform3f(location(uniform), (float) x, (float) y, (float) z);
    }

    public void set(String uniform, Matrix4f matrix) {
        // as many matrices as the buffer has left are handed over, and the driver refuses more than the uniform holds
        GL20C.glUniformMatrix4fv(location(uniform), false, matrix.get(FLOATS.clear().limit(16)));
    }

    /** The first {@code count} of an array of vec4. */
    public void setVectors(String uniform, float[] values, int count) {
        GL20C.glUniform4fv(location(uniform), FLOATS.clear().put(values, 0, count * 4).flip());
    }

    /** The first {@code count} of an array of mat4. */
    public void setMatrices(String uniform, float[] values, int count) {
        GL20C.glUniformMatrix4fv(location(uniform), false, FLOATS.clear().put(values, 0, count * 16).flip());
    }

    private int location(String uniform) {
        return locations.computeIfAbsent(uniform, name -> GL20C.glGetUniformLocation(id, name));
    }
}
