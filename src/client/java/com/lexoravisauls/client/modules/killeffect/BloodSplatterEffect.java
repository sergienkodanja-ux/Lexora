package com.lexoravisauls.client.modules.killeffect;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Realistic Physics-based Blood Splatter kill effect ("Брызги крови на месте смерти").
 * Features:
 * - 3D flying blood drops with gravity, aerodynamic drag, and block raycast collisions
 * - Drops hitting the floor create procedural organic puddles (splats) on block surfaces
 * - High-speed impacts produce secondary splash droplets bouncing off the floor
 * - Dynamic lighting from local block light and directional surface shading
 * - Splats procedurally grow, dry, darken, and fade out smoothly over configurable duration
 */
public class BloodSplatterEffect implements KillEffect<BloodSplatterEffect.State> {

    private static final int MAX_DROPS = 900;
    private static final int MAX_SPLATS = 700;
    private static final int RING = 6;
    private static final int SPLAT_SEGMENTS = 14;
    private static final double RANGE_SQ = 96.0 * 96.0;
    private static final double GRAVITY = 0.045;
    private static final double DRAG = 0.985;
    private static final int MAX_FLIGHT_TICKS = 120;

    @Override
    public State onStart(LivingEntity victim, double x, double y, double z, Random random) {
        float width = victim != null ? MathHelper.clamp(victim.getWidth(), 0.3f, 1.6f) : 0.6f;
        float height = victim != null ? MathHelper.clamp(victim.getHeight(), 0.3f, 2.6f) : 1.8f;
        Vec3d center = new Vec3d(x, y + height * 0.6, z);

        int color = KillEffectSettings.color("Blood Splatter Color", 0x8A0303) | 0xFF000000;
        int amount = Math.round(KillEffectSettings.slider("Blood Splatter Amount", 70.0f));
        float power = KillEffectSettings.slider("Blood Splatter Power", 1.0f);
        float size = KillEffectSettings.slider("Blood Splatter Size", 1.0f);
        float time = KillEffectSettings.slider("Blood Splatter Time", 6.0f);

        State state = new State(time);
        state.burst(center, width, height, amount, power, size, color);
        return state;
    }

    @Override
    public int getDurationTicks(State state) {
        return Math.max(20, Math.round(state.splatSeconds * 20.0f));
    }

    @Override
    public void tick(State state) {
        if (state != null) {
            state.tick();
        }
    }

    @Override
    public void render(State state, MatrixStack matrices, Camera camera, VertexConsumerProvider consumers,
                       Vec3d camPos, float progress, float ageWithDelta, Random random) {
        if (state != null) {
            float tickDelta = ageWithDelta - (float) Math.floor(ageWithDelta);
            state.render(matrices, camera, tickDelta);
        }
    }

    public static final class State {
        final float splatSeconds;
        final List<Drop> drops = new ArrayList<>();
        final List<Splat> splats = new ArrayList<>();
        int splatCounter = 0;
        final long startTime;

        State(float splatSeconds) {
            this.splatSeconds = Math.max(1.0f, splatSeconds);
            this.startTime = System.currentTimeMillis();
        }

        public void burst(Vec3d center, float width, float height, int count, float power, float scale, int color) {
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            for (int i = 0; i < count; i++) {
                double angle = rnd.nextDouble() * Math.PI * 2.0;
                double horizontal = (0.05 + rnd.nextDouble() * 0.24) * power;
                double up = (0.06 + rnd.nextDouble() * 0.34) * power;
                Vec3d origin = center.add(
                        (rnd.nextDouble() - 0.5) * width * 0.6,
                        (rnd.nextDouble() - 0.5) * height * 0.5,
                        (rnd.nextDouble() - 0.5) * width * 0.6);
                Vec3d velocity = new Vec3d(Math.cos(angle) * horizontal, up, Math.sin(angle) * horizontal);
                float size = (float) (0.025 + Math.pow(rnd.nextDouble(), 2.2) * 0.075) * scale;
                addDrop(origin, velocity, size, shade(color, 0.82f + rnd.nextFloat() * 0.3f)).scaleRef = scale;
            }
        }

        private Drop addDrop(Vec3d origin, Vec3d velocity, float size, int color) {
            Drop drop = new Drop(origin, velocity, size, color);
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null) drop.light = light(origin);
            drops.add(drop);
            while (drops.size() > MAX_DROPS) drops.remove(0);
            return drop;
        }

        public void tick() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world == null || client.player == null) {
                drops.clear();
                splats.clear();
                return;
            }
            long now = System.currentTimeMillis();
            long splatLife = (long) (splatSeconds * 1000f);
            splats.removeIf(s -> now - s.start > splatLife);

            List<Drop> secondary = null;
            Iterator<Drop> it = drops.iterator();
            while (it.hasNext()) {
                Drop d = it.next();
                d.prev = d.pos;
                d.age++;
                if (d.age > MAX_FLIGHT_TICKS) { it.remove(); continue; }

                Vec3d vel = new Vec3d(d.vel.x * DRAG, (d.vel.y - GRAVITY) * DRAG, d.vel.z * DRAG);
                Vec3d next = d.pos.add(vel);
                BlockHitResult hit = client.world.raycast(new RaycastContext(
                        d.pos, next,
                        RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.ANY,
                        client.player));

                if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
                    Direction face = hit.getSide();
                    Vec3d at = hit.getPos();
                    if (face == Direction.UP) {
                        float speed = (float) vel.length();
                        float radius = d.size * (2.2f + Math.min(speed, 0.8f) * 4.0f);
                        splats.add(new Splat(at, radius, d.color, now, ThreadLocalRandom.current().nextLong(),
                                light(at), splatCounter++ % 40));
                        while (splats.size() > MAX_SPLATS) splats.remove(0);

                        if (d.size > 0.055f * d.scaleRef && speed > 0.25f && !d.child) {
                            if (secondary == null) secondary = new ArrayList<>();
                            ThreadLocalRandom rnd = ThreadLocalRandom.current();
                            int n = 2 + rnd.nextInt(3);
                            for (int k = 0; k < n; k++) {
                                double a = rnd.nextDouble() * Math.PI * 2.0;
                                double h = 0.03 + rnd.nextDouble() * 0.07;
                                Drop c = new Drop(at.add(0, 0.02, 0),
                                        new Vec3d(Math.cos(a) * h + vel.x * 0.25, 0.05 + rnd.nextDouble() * 0.08,
                                                Math.sin(a) * h + vel.z * 0.25),
                                        d.size * 0.35f, d.color);
                                c.child = true;
                                secondary.add(c);
                            }
                        }
                        it.remove();
                        continue;
                    }
                    if (face == Direction.DOWN) {
                        vel = new Vec3d(vel.x * 0.4, -Math.abs(vel.y) * 0.1, vel.z * 0.4);
                    } else {
                        double vx = face.getAxis() == Direction.Axis.X ? -vel.x * 0.12 : vel.x * 0.3;
                        double vz = face.getAxis() == Direction.Axis.Z ? -vel.z * 0.12 : vel.z * 0.3;
                        vel = new Vec3d(vx, Math.min(vel.y, 0.0) * 0.5, vz);
                    }
                    Vec3d normal = new Vec3d(face.getOffsetX(), face.getOffsetY(), face.getOffsetZ());
                    d.pos = at.add(normal.multiply(0.01));
                    d.vel = vel;
                    continue;
                }
                d.pos = next;
                d.vel = vel;
                if ((d.age & 3) == 0) d.light = light(next);
            }
            if (secondary != null) {
                for (Drop c : secondary) addDrop(c.pos, c.vel, c.size, c.color);
            }
        }

        public void render(MatrixStack matrices, Camera camera, float partialTicks) {
            if (camera == null || (drops.isEmpty() && splats.isEmpty())) return;
            Vec3d cam = camera.getPos();
            long now = System.currentTimeMillis();
            float splatLife = splatSeconds * 1000f;
            float pt = Math.max(0f, Math.min(1f, partialTicks));

            matrices.push();
            matrices.translate(-cam.x, -cam.y, -cam.z);
            Matrix4f view = matrices.peek().getPositionMatrix();

            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);

            BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);

            int quads = 0;
            for (Splat s : splats) {
                if (s.pos.squaredDistanceTo(cam) > RANGE_SQ) continue;
                quads += appendSplat(buffer, view, s, (now - s.start) / splatLife, now - s.start);
            }
            for (Drop d : drops) {
                Vec3d p = d.prev.add(d.pos.subtract(d.prev).multiply(pt));
                if (p.squaredDistanceTo(cam) > RANGE_SQ) continue;
                quads += appendDrop(buffer, view, p, d);
            }

            BuiltBuffer built = buffer.endNullable();
            if (quads > 0 && built != null) {
                BufferRenderer.drawWithGlobalProgram(built);
            }

            matrices.pop();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }

        private static int appendDrop(BufferBuilder b, Matrix4f m, Vec3d p, Drop d) {
            Vec3d dir = d.vel;
            double speed = dir.length();
            if (speed < 1.0E-4) dir = new Vec3d(0, -1, 0); else dir = dir.multiply(1.0 / speed);
            float r = d.size * 0.5f;
            float head = r * 0.9f;
            float tail = r * (1.6f + (float) Math.min(speed, 0.9) * 5.5f);

            Vec3d up = Math.abs(dir.y) > 0.95 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
            Vec3d s1 = dir.crossProduct(up).normalize();
            Vec3d s2 = dir.crossProduct(s1).normalize();

            Vec3d front = p.add(dir.multiply(head));
            Vec3d back = p.subtract(dir.multiply(tail));
            Vec3d ringCenter = p.add(dir.multiply(head * 0.15));
            Vec3d[] ring = new Vec3d[RING];
            Vec3d[] normals = new Vec3d[RING];
            for (int i = 0; i < RING; i++) {
                double a = i * Math.PI * 2.0 / RING;
                Vec3d n = s1.multiply(Math.cos(a)).add(s2.multiply(Math.sin(a)));
                normals[i] = n;
                ring[i] = ringCenter.add(n.multiply(r));
            }
            float light = d.light;
            int quads = 0;
            for (int i = 0; i < RING; i++) {
                int j = (i + 1) % RING;
                Vec3d n = normals[i].add(normals[j]).normalize();

                int cf = lit(d.color, n.add(dir.multiply(0.6)).normalize(), light, true);
                int cb = lit(d.color, n.add(dir.multiply(-0.3)).normalize(), light, false);
                tri(b, m, front, ring[i], ring[j], cf, cf, cf);
                int tailColor = withAlpha(shade(cb, 0.8f), 150);
                tri(b, m, ring[i], back, ring[j], cb, tailColor, cb);
                quads += 2;
            }
            return quads;
        }

        private static int appendSplat(BufferBuilder b, Matrix4f m, Splat s, float life, long ageMs) {
            if (life >= 1.0f) return 0;
            float grow = 1.0f - (float) Math.pow(1.0f - Math.min(1f, ageMs / 260f), 3);
            float fade = 1.0f - smooth((life - 0.7f) / 0.3f);
            float dry = smooth(life / 0.8f);
            float radius = s.radius * (0.35f + 0.65f * grow);
            int base = shade(s.color, s.light * (1.0f - 0.45f * dry));
            int centerCol = withAlpha(shade(base, 0.72f), Math.round(235 * fade));
            int edgeCol = withAlpha(base, Math.round(205 * fade));
            int rimCol = withAlpha(base, 0);
            if (fade <= 0.01f) return 0;

            double y = s.pos.y + 0.006 + s.layer * 0.0004;
            Vec3d c = new Vec3d(s.pos.x, y, s.pos.z);
            float[] radii = new float[SPLAT_SEGMENTS];
            for (int i = 0; i < SPLAT_SEGMENTS; i++) {
                radii[i] = radius * (0.72f + noise(s.seed, i) * 0.5f);
            }
            int quads = 0;
            for (int i = 0; i < SPLAT_SEGMENTS; i++) {
                int j = (i + 1) % SPLAT_SEGMENTS;
                double a1 = i * Math.PI * 2.0 / SPLAT_SEGMENTS;
                double a2 = j * Math.PI * 2.0 / SPLAT_SEGMENTS;
                Vec3d p1 = c.add(Math.cos(a1) * radii[i], 0, Math.sin(a1) * radii[i]);
                Vec3d p2 = c.add(Math.cos(a2) * radii[j], 0, Math.sin(a2) * radii[j]);
                Vec3d o1 = c.add(Math.cos(a1) * radii[i] * 1.18, 0, Math.sin(a1) * radii[i] * 1.18);
                Vec3d o2 = c.add(Math.cos(a2) * radii[j] * 1.18, 0, Math.sin(a2) * radii[j] * 1.18);
                tri(b, m, c, p1, p2, centerCol, edgeCol, edgeCol);
                quad(b, m, p1, o1, o2, p2, edgeCol, rimCol, rimCol, edgeCol);
                quads += 2;
            }
            return quads;
        }

        private static int lit(int color, Vec3d normal, float light, boolean highlight) {
            double lx = 0.35, ly = 0.85, lz = 0.25;
            double dot = Math.max(0.0, normal.x * lx + normal.y * ly + normal.z * lz);
            float k = (float) (0.45 + 0.75 * dot) * light;
            int c = shade(color, k);
            if (highlight && dot > 0.8) c = mix(c, 0xFFFF9A9A, (float) ((dot - 0.8) / 0.2) * 0.45f * light);
            return c;
        }

        private static float light(Vec3d pos) {
            try {
                MinecraftClient client = MinecraftClient.getInstance();
                if (client.world == null) return 1.0f;
                int raw = client.world.getLightLevel(BlockPos.ofFloored(pos.x, pos.y, pos.z));
                return 0.3f + 0.7f * (raw / 15.0f);
            } catch (Throwable t) {
                return 1.0f;
            }
        }

        private static void tri(BufferBuilder b, Matrix4f m, Vec3d a, Vec3d c, Vec3d d, int ca, int cc, int cd) {
            vertex(b, m, a, ca);
            vertex(b, m, c, cc);
            vertex(b, m, d, cd);
            vertex(b, m, d, cd);
        }

        private static void quad(BufferBuilder b, Matrix4f m, Vec3d p1, Vec3d p2, Vec3d p3, Vec3d p4,
                                 int c1, int c2, int c3, int c4) {
            vertex(b, m, p1, c1);
            vertex(b, m, p2, c2);
            vertex(b, m, p3, c3);
            vertex(b, m, p4, c4);
        }

        private static void vertex(BufferBuilder buffer, Matrix4f matrix, Vec3d p, int color) {
            float r = ((color >> 16) & 255) / 255.0f;
            float g = ((color >> 8) & 255) / 255.0f;
            float b = (color & 255) / 255.0f;
            float a = ((color >>> 24) & 255) / 255.0f;
            buffer.vertex(matrix, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a);
        }

        private static int shade(int color, float k) {
            int a = (color >>> 24) & 255;
            int r = Math.min(255, Math.round(((color >> 16) & 255) * k));
            int g = Math.min(255, Math.round(((color >> 8) & 255) * k));
            int bl = Math.min(255, Math.round((color & 255) * k));
            return (a << 24) | (r << 16) | (g << 8) | bl;
        }

        private static int mix(int first, int second, float t) {
            t = Math.max(0f, Math.min(1f, t));
            int a = (first >>> 24) & 255;
            int r = Math.round(((first >> 16) & 255) * (1 - t) + ((second >> 16) & 255) * t);
            int g = Math.round(((first >> 8) & 255) * (1 - t) + ((second >> 8) & 255) * t);
            int b = Math.round((first & 255) * (1 - t) + (second & 255) * t);
            return (a << 24) | (r << 16) | (g << 8) | b;
        }

        private static int withAlpha(int color, int alpha) {
            return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
        }

        private static float smooth(float v) {
            float t = Math.max(0f, Math.min(1f, v));
            return t * t * (3f - 2f * t);
        }

        private static float noise(long seed, int salt) {
            long value = seed + 0x9E3779B97F4A7C15L * (salt + 1L);
            value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
            value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
            return ((value ^ (value >>> 31)) >>> 40) / 16777215.0f;
        }
    }

    private static final class Drop {
        Vec3d pos, prev, vel;
        final float size;
        final int color;
        float light = 1.0f;
        int age;
        boolean child;
        float scaleRef = 1.0f;

        Drop(Vec3d pos, Vec3d vel, float size, int color) {
            this.pos = pos;
            this.prev = pos;
            this.vel = vel;
            this.size = size;
            this.color = color | 0xFF000000;
        }
    }

    private static final class Splat {
        final Vec3d pos;
        final float radius;
        final int color;
        final long start;
        final long seed;
        final float light;
        final int layer;

        Splat(Vec3d pos, float radius, int color, long start, long seed, float light, int layer) {
            this.pos = pos;
            this.radius = radius;
            this.color = color;
            this.start = start;
            this.seed = seed;
            this.light = light;
            this.layer = layer;
        }
    }
}
