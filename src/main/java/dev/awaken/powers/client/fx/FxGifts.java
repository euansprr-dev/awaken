package dev.awaken.powers.client.fx;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3fc;

/**
 * What a weapon's rank looks like when it does something (Arms, SPEC §74.7), in the weapon's own light: a body thrown with
 * its wake behind it, a crescent running on along the ground and the groove it leaves, the cut that hangs over that groove,
 * the streak a killing blow sends on, and the single line of a judgement. On the shared effects engine: its budget, its
 * density setting, its distance.
 */
public final class FxGifts {
    private FxGifts() {}

    private static final int THROW = 0, REACH = 1, HANGING = 2, FOLLOW = 3, JUDGEMENT = 4;
    /** How long a hanging cut hangs (RankGifts.CUT_TICKS). */
    private static final int HANG = 30;

    /** {@code gift}: arms.RankGifts.Gift's ordinal. {@code way} is its direction, with its length where that matters. */
    public static void show(int gift, int entity, Vector3fc at, Vector3fc way, int rgb) {
        double x = at.x(), y = at.y(), z = at.z();
        if (!FxWorld.begin(x, y, z, entity * 31 + FxWorld.ticks * 17 + gift)) return;
        int own = 0xFF000000 | rgb, hot = FxWorld.mix(own, 0xFFFFFFFF, 0.6f);
        float len = Mth.sqrt(way.x() * way.x() + way.y() * way.y() + way.z() * way.z());
        float dx = len < 1e-3f ? 0 : way.x() / len, dy = len < 1e-3f ? 1 : way.y() / len, dz = len < 1e-3f ? 0 : way.z() / len;
        Minecraft mc = Minecraft.getInstance();
        Entity on = entity < 0 || mc.level == null ? null : mc.level.getEntity(entity);
        switch (gift) {
            case THROW -> {
                if (on == null) { // the thrown body met someone
                    FxRecipes.ring(x, y, z, 0.2f, 1.5f, 0.34f, 0.04f, 7, FxWorld.alpha(hot, 0.9f), FxWorld.alpha(own, 0), dx, dy, dz);
                    FxRecipes.guardSpark(x, y, z, -dx, 0.2, -dz, own, 0.8f, false);
                    return;
                }
                // pushed off the blade: a crescent opening behind it, and its own wake until it lands
                crescent(x - dx * 0.5, y, z - dz * 0.5, -dz, 0, dx, 0, 1, 0, 0.95f, 0.6f, 205, 130, 4, own, 0.9f);
                Shape t = FxRecipes.attach(FxWorld.shape(Shape.TRAIL, 18), on, Anchors.BODY);
                if (t != null) {
                    t.a = Math.min(0.6f, on.getBbWidth() * 0.45f);
                    t.c0 = FxWorld.alpha(own, 0.55f);
                    t.c1 = FxWorld.alpha(own, 0);
                    t.fadeOut = 8;
                    t.pushHistory(t.x, t.y, t.z);
                }
            }
            case REACH, HANGING -> {
                if (len < 1e-3f) { // the cut found a body
                    FxRecipes.guardSpark(x, y, z, 0, 1, 0, own, 0.7f, false);
                    return;
                }
                float flat = Mth.sqrt(dx * dx + dz * dz);
                if (flat < 1e-3f) return;
                float fx = dx / flat, fz = dz / flat;
                boolean hangs = gift == HANGING;
                groove(x, y, z, way, own, hot, hangs ? HANG + 6 : 16);
                int ticks = Math.max(2, Math.round(len));
                Shape c = crescent(x, y + 0.15, z, -fz, 0, fx, 0, 1, 0, 1.15f, 0.75f, 20, 140, 3, own, 0.95f);
                if (c != null) { // it runs a block a tick, as the server's does
                    c.vx = way.x() / ticks;
                    c.vy = way.y() / ticks;
                    c.vz = way.z() / ticks;
                    c.life = ticks + 3;
                    c.flags |= Shape.HANG;
                }
                if (hangs) hang(x, y, z, way, fx, fz, len, own);
            }
            case FOLLOW -> {
                Shape s = streak(x, y, z, dx, dy, dz, len, 0.16f, 3, own);
                if (s != null) s.c1 = 0xFFFFFFFF;
                FxRecipes.guardSpark(x + way.x(), y + way.y(), z + way.z(), dx, 0.3, dz, own, 0.9f, false);
            }
            case JUDGEMENT -> {
                float h = Math.max(1.4f, way.y());
                // one line from well over its head to the ground, and the ground answering
                streak(x, y + h * 0.5 + 2.4, z, 0, -1, 0, h + 2.4f, 0.24f, 2, own);
                FxRecipes.ring(x, y - h * 0.5 + 0.08, z, 0.2f, 2.1f, 0.5f, 0.05f, 10, FxWorld.alpha(hot, 0.95f), FxWorld.alpha(own, 0), 0, 1, 0);
                Shape col = FxWorld.shape(Shape.COLUMN, 9);
                if (col != null) {
                    col.x = x;
                    col.y = y - h * 0.5;
                    col.z = z;
                    col.a = h + 2.2f;
                    col.b = 0.16f;
                    col.c0 = FxWorld.alpha(own, 0.9f);
                    col.c1 = FxWorld.alpha(own, 0.2f);
                    col.c2 = hot;
                    col.fadeIn = 0;
                    col.fadeOut = 6;
                }
                FxRecipes.guardSpark(x, y, z, 0, 1, 0, own, 1.1f, false);
            }
            default -> {}
        }
    }

    /** A crescent standing in the plane of two unit axes, from {@code start} through {@code sweep} degrees. */
    private static @org.jspecify.annotations.Nullable Shape crescent(double x, double y, double z, float nx, float ny, float nz, float ux, float uy, float uz,
                                                                     float radius, float band, float start, float sweep, int ticks, int own, float alpha) {
        Shape s = FxWorld.shape(Shape.SLASH, ticks * 2 + 5);
        if (s == null) return null;
        s.x = x;
        s.y = y;
        s.z = z;
        s.nx = nx;
        s.ny = ny;
        s.nz = nz;
        s.ux = ux;
        s.uy = uy;
        s.uz = uz;
        s.a = radius;
        s.b = band;
        s.c = start * Mth.DEG_TO_RAD;
        s.range = sweep * Mth.DEG_TO_RAD;
        s.d = ticks;
        s.c0 = FxWorld.alpha(own, alpha);
        s.c1 = 0xFFFFFFFF;
        s.fadeIn = 0;
        s.fadeOut = 3;
        return s;
    }

    private static @org.jspecify.annotations.Nullable Shape streak(double x, double y, double z, float dx, float dy, float dz, float len, float width, int ticks, int own) {
        Shape s = crescent(x, y, z, dx, dy, dz, 0, 1, 0, len * 0.5f, len * 0.5f, 0, 0, ticks, own, 0.95f);
        if (s == null) return null;
        s.flags |= Shape.THRUST;
        s.c = width;
        return s;
    }

    /** The line it cut in the ground, glowing in the weapon's light and cooling. */
    private static void groove(double x, double y, double z, Vector3fc way, int own, int hot, int life) {
        Shape s = FxWorld.shape(Shape.FISSURE, life);
        if (s == null) return;
        s.x = x;
        s.y = y;
        s.z = z;
        int per = 9;
        double gy = y;
        for (int i = 0; i < per; i++) {
            double k = i / (double) (per - 1), px = x + way.x() * k, pz = z + way.z() * k;
            double g = FxWorld.groundY(px, y + way.y() * k + 0.6, pz);
            if (Math.abs(g - gy) < 1.6) gy = g;
            s.hx[i] = px;
            s.hy[i] = gy + 0.04;
            s.hz[i] = pz;
        }
        s.hn = per;
        s.emitParam = per;
        s.a = 0.16f;
        s.c0 = hot;
        s.c1 = own;
        s.c2 = FxWorld.alpha(own, 0.5f);
        s.fadeIn = 0;
        s.fadeOut = 8;
    }

    /** The cut left standing over the groove: a long shallow arc leaning off upright, so it shows from behind it too. */
    private static void hang(double x, double y, double z, Vector3fc way, float fx, float fz, float len, int own) {
        float radius = len * 1.1f, half = (float) Math.asin(Math.min(1, len * 0.5f / radius)) * Mth.RAD_TO_DEG;
        float lean = 0.55f, up = Mth.sqrt(1 - lean * lean);
        float ux = -fz * lean, uz = fx * lean;
        double drop = radius - 1.35;
        Shape s = crescent(x + way.x() * 0.5 - ux * drop, y + way.y() * 0.5 - up * drop, z + way.z() * 0.5 - uz * drop,
                fx, 0, fz, ux, up, uz, radius, 0.85f, 90 + half, -2 * half, 4, own, 0.75f);
        if (s == null) return;
        s.flags |= Shape.HANG;
        s.age = -2; // it opens behind the crescent that runs ahead of it
        s.life = HANG;
        s.fadeOut = 7;
    }
}
