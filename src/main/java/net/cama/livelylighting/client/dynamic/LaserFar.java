package net.cama.livelylighting.client.dynamic;

import com.mojang.logging.LogUtils;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Where a laser lands beyond the chunks this client holds (0.12.1): Distant Horizons' own raycast over its level-of-detail
 * data ({@code DhApi.Delayed.terrainRepo.raycast}, DH 3.3), asked by reflection only while the mod is loaded. The client has
 * no blocks out there, so the game's ray passes through the far hills that DH draws.
 *
 * <p>DH reads its data from its own store, which can take milliseconds, so the question goes to one background thread (one
 * question at a time, at most every other tick per laser and again at once after a turn of more than a degree); the frame
 * never waits. What comes back is a distance along the beam, kept per holder and hand and used with the beam's direction of
 * the moment, so a sweep moves the far end smoothly between answers. Switch: {@code -Dlivelylighting.laserFar=false}.
 */
final class LaserFar {
    static final boolean LOADED = !"false".equalsIgnoreCase(System.getProperty("livelylighting.laserFar"))
            && ModList.get() != null && ModList.get().isLoaded("distanthorizons");
    /** Logs each of DH's hits with what it hit ({@code -Dlivelylighting.laserFarDebug=true}). */
    private static final boolean DEBUG = Boolean.getBoolean("livelylighting.laserFarDebug");

    /** A distance along the beam from the eye where DH's terrain stops it; NaN: nothing within the range, or not known yet. */
    private static final class Answer {
        volatile double distance = Double.NaN;
        volatile boolean known;
        long askedTick = Long.MIN_VALUE;
        Vec3 askedDir = Vec3.ZERO;
    }

    private static final Map<Long, Answer> ANSWERS = new HashMap<>();
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static ExecutorService worker;
    private static boolean broken;
    private static Field terrainRepo, worldProxy, success, payload, pos, px, py, pz;
    private static Method raycast, singlePlayerLevel, createSoftCache;
    private static Object cache;
    /** When the cache was made: it keeps what DH answered for a column, so it is made anew every two seconds to see land
     *  DH has taken in since (one kept for good held "nothing here" for land explored after it was made). */
    private static long cacheMadeAt;

    private LaserFar() {
    }

    /**
     * The distance from {@code eye} along {@code dir} at which DH's terrain stops the beam, between {@code from} and
     * {@code to} (both distances from the eye), as last answered; NaN for none or not yet. Asks again in the background when
     * the last answer is old or was for another direction.
     */
    static double distance(long key, long tick, Vec3 eye, Vec3 dir, double from, double to) {
        if (!LOADED || broken || to - from < 1.0) return Double.NaN;
        Answer answer = ANSWERS.computeIfAbsent(key, k -> new Answer());
        boolean turned = answer.askedDir.dot(dir) < 0.99985; // about a degree
        if ((turned || tick - answer.askedTick >= 2) && BUSY.compareAndSet(false, true)) {
            answer.askedTick = tick;
            answer.askedDir = dir;
            ask(answer, eye, dir, from, to);
        }
        if (!answer.known) return Double.NaN;
        double d = answer.distance;
        return d >= from && d <= to ? d : Double.NaN;
    }

    /** Forgets every answer (a level changed). */
    static void clear() {
        ANSWERS.clear();
        cache = null;
    }

    private static void ask(Answer answer, Vec3 eye, Vec3 dir, double from, double to) {
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Lively Lighting laser far");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
        }
        final double sx = eye.x + dir.x * from, sy = eye.y + dir.y * from, sz = eye.z + dir.z * from;
        final int reach = (int) Math.ceil(to - from);
        worker.execute(() -> {
            try {
                answer.distance = raycast(eye, dir, sx, sy, sz, reach, from);
                answer.known = true;
            } catch (java.lang.reflect.InvocationTargetException e) {
                // DH said no for now (no level loaded yet, a level closing): nothing known, ask again later
                answer.known = false;
            } catch (Throwable t) {
                if (!broken) LogUtils.getLogger().warn("Lively Lighting: Distant Horizons' raycast failed, lasers end at the loaded chunks", t);
                broken = true;
            } finally {
                BUSY.set(false);
            }
        });
    }

    /** One raycast on the worker: the distance from the eye to the face of the block DH hit, NaN for none. */
    private static double raycast(Vec3 eye, Vec3 dir, double sx, double sy, double sz, int reach, double from) throws ReflectiveOperationException {
        if (raycast == null) {
            Class<?> delayed = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed");
            terrainRepo = delayed.getField("terrainRepo");
            worldProxy = delayed.getField("worldProxy");
            Class<?> repo = Class.forName("com.seibel.distanthorizons.api.interfaces.data.IDhApiTerrainDataRepo");
            Class<?> levelWrapper = Class.forName("com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper");
            Class<?> cacheClass = Class.forName("com.seibel.distanthorizons.api.interfaces.data.IDhApiTerrainDataCache");
            raycast = repo.getMethod("raycast", levelWrapper, double.class, double.class, double.class, float.class, float.class,
                    float.class, int.class, cacheClass);
            createSoftCache = repo.getMethod("createSoftCache");
            singlePlayerLevel = Class.forName("com.seibel.distanthorizons.api.interfaces.world.IDhApiWorldProxy").getMethod("getSinglePlayerLevel");
            Class<?> result = Class.forName("com.seibel.distanthorizons.api.objects.DhApiResult");
            success = result.getField("success");
            payload = result.getField("payload");
            pos = Class.forName("com.seibel.distanthorizons.api.objects.data.DhApiRaycastResult").getField("pos");
            Class<?> vec = Class.forName("com.seibel.distanthorizons.api.objects.math.DhApiVec3i");
            px = vec.getField("x");
            py = vec.getField("y");
            pz = vec.getField("z");
        }
        Object repo = terrainRepo.get(null), proxy = worldProxy.get(null);
        if (repo == null || proxy == null) return Double.NaN;
        Object level = singlePlayerLevel.invoke(proxy);
        if (level == null) return Double.NaN;
        long now = System.nanoTime();
        if (cache == null || now - cacheMadeAt > 2_000_000_000L) {
            Object old = cache;
            cache = createSoftCache.invoke(repo);
            cacheMadeAt = now;
            if (old instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception ignored) {
                }
            }
        }
        Object res = raycast.invoke(repo, level, sx, sy, sz, (float) dir.x, (float) dir.y, (float) dir.z, reach, cache);
        if (res == null || !success.getBoolean(res)) {
            if (DEBUG) LogUtils.getLogger().info("Lively Lighting laser far: from {} {} {} for {}: DH said no ({})", String.format("%.2f", sx),
                    String.format("%.2f", sy), String.format("%.2f", sz), reach, res == null ? "no result" : res.getClass().getField("message").get(res));
            return Double.NaN;
        }
        Object hit = payload.get(res);
        if (hit == null) {
            if (DEBUG) LogUtils.getLogger().info("Lively Lighting laser far: from {} {} {} for {}: DH hit nothing ({})", String.format("%.2f", sx),
                    String.format("%.2f", sy), String.format("%.2f", sz), reach, res.getClass().getField("message").get(res));
            return Double.NaN;
        }
        Object p = pos.get(hit);
        if (p == null) return Double.NaN;
        int x = px.getInt(p), y = py.getInt(p), z = pz.getInt(p);
        if (DEBUG) {
            Object point = hit.getClass().getField("dataPoint").get(hit);
            StringBuilder sb = new StringBuilder();
            if (point != null) {
                for (Field f : point.getClass().getFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    sb.append(f.getName()).append('=').append(f.get(point)).append(' ');
                }
            }
            LogUtils.getLogger().info("Lively Lighting laser far: from {} {} {} along {} {} {} for {}: DH hit {} {} {} ({})",
                    String.format("%.2f", sx), String.format("%.2f", sy), String.format("%.2f", sz), String.format("%.4f", dir.x),
                    String.format("%.4f", dir.y), String.format("%.4f", dir.z), reach, x, y, z, sb.toString().trim());
        }
        // where the beam enters that block (slabs), or its middle if the beam only grazes it
        double tEnter = Double.NEGATIVE_INFINITY, tExit = Double.POSITIVE_INFINITY;
        double[] o = {eye.x, eye.y, eye.z}, d = {dir.x, dir.y, dir.z}, lo = {x, y, z};
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1.0e-9) {
                if (o[i] < lo[i] || o[i] > lo[i] + 1) {
                    tEnter = Double.NaN;
                    break;
                }
                continue;
            }
            double t0 = (lo[i] - o[i]) / d[i], t1 = (lo[i] + 1 - o[i]) / d[i];
            tEnter = Math.max(tEnter, Math.min(t0, t1));
            tExit = Math.min(tExit, Math.max(t0, t1));
        }
        if (Double.isNaN(tEnter) || tEnter > tExit || tEnter < from - 1.0) {
            return new Vec3(x + 0.5 - eye.x, y + 0.5 - eye.y, z + 0.5 - eye.z).dot(dir);
        }
        return tEnter;
    }
}
