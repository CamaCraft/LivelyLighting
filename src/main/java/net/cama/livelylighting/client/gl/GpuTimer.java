package net.cama.livelylighting.client.gl;

import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL33C;

/** What a pass takes on the graphics card: a sample now and then, read back once the card has it, so nothing waits. */
public final class GpuTimer {
    private int query;
    private boolean running, pending;
    private double averageMs;

    /** Before the pass. Does nothing while the last sample is out or another timer runs. */
    public void begin() {
        if (query == 0) query = GL15C.glGenQueries();
        if (pending && GL15C.glGetQueryObjecti(query, GL15C.GL_QUERY_RESULT_AVAILABLE) != 0) {
            double ms = GL33C.glGetQueryObjecti64(query, GL15C.GL_QUERY_RESULT) / 1.0e6;
            averageMs = averageMs == 0 ? ms : averageMs * 0.9 + ms * 0.1;
            pending = false;
        }
        if (pending || GL15C.glGetQueryi(GL33C.GL_TIME_ELAPSED, GL15C.GL_CURRENT_QUERY) != 0) return;
        GL15C.glBeginQuery(GL33C.GL_TIME_ELAPSED, query);
        running = true;
    }

    public void end() {
        if (!running) return;
        GL15C.glEndQuery(GL33C.GL_TIME_ELAPSED);
        running = false;
        pending = true;
    }

    public double averageMs() {
        return averageMs;
    }
}
