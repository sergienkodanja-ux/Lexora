package com.lexoravisauls.client.utils;

import com.lexoravisauls.client.core.ClientData;
import com.lexoravisauls.client.gui.LexoraGui;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class TrailManager {

    private static final Identifier BLOOM_TEX = Identifier.of("lexoravisauls", "textures/gui/bloom.png");
    private static final float[] BEAM_BOW = new float[]{0.0f, 0.8660254f, 0.8660254f, 0.0f};
    private static final Random RANDOM = new Random();

    // Mode "Обычный" points
    private static final List<TailPoint> points = new ArrayList<>();
    private static Vec3d lastAddedPoint;

    // Mode "Осколки" bursts
    private static final List<ScarBurst> bursts = new ArrayList<>();
    private static Vec3d lastBurstPos;
    private static long lastBurstMs;
    private static long burstSeq;

    public static class TailPoint {
        public final Vec3d pos;
        public final long spawnMs;

        public TailPoint(Vec3d pos, long spawnMs) {
            this.pos = pos;
            this.spawnMs = spawnMs;
        }
    }

    public static void onTick() {
        boolean enabled = isEnabled();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || !enabled) {
            points.clear();
            bursts.clear();
            lastAddedPoint = null;
            lastBurstPos = null;
            return;
        }

        long now = System.currentTimeMillis();
        String mode = getMode();

        if ("Обычный".equalsIgnoreCase(mode)) {
            // Сбор точек для обычного следа (ленты)
            Vec3d playerPos = mc.player.getPos().add(0, mc.player.getHeight() * 0.5, 0);
            if (lastAddedPoint == null || lastAddedPoint.squaredDistanceTo(playerPos) >= 0.008) {
                points.add(new TailPoint(playerPos, now));
                lastAddedPoint = playerPos;
            }

            long lifetime = Math.max(100L, Math.round(getTrailLength() * 60.0));
            points.removeIf(p -> (now - p.spawnMs) > lifetime);
            if (points.size() > 512) {
                points.subList(0, points.size() - 512).clear();
            }
        } else {
            // Режим "Осколки" (динамические вспышки и осколки)
            spawnBurst(mc, now);
        }
    }

    private static void spawnBurst(MinecraftClient mc, long now) {
        Vec3d playerPos = mc.player.getPos();
        float density = getShardsDensity();
        long minInterval = Math.max(12L, (long) (200.0f / Math.max(1.0f, density)));

        boolean movedEnough = lastBurstPos == null || lastBurstPos.distanceTo(playerPos) >= 0.2;
        if (movedEnough && (now - lastBurstMs) >= minInterval) {
            lastBurstMs = now;
            double dx, dy, dz;
            if (lastBurstPos != null) {
                dx = playerPos.x - lastBurstPos.x;
                dy = playerPos.y - lastBurstPos.y;
                dz = playerPos.z - lastBurstPos.z;
            } else {
                Vec3d vel = mc.player.getVelocity();
                dx = vel.x;
                dy = vel.y;
                dz = vel.z;
            }

            double horiz = Math.sqrt(dx * dx + dz * dz);
            float dirX = horiz > 1.0E-4 ? (float) (dx / horiz) : 1.0f;
            float dirZ = horiz > 1.0E-4 ? (float) (dz / horiz) : 0.0f;
            float dirY = (float) MathHelper.clamp(dy / Math.max(horiz, 0.05), -0.6, 0.6);

            ScarBurst burst = new ScarBurst(playerPos.x, playerPos.y, playerPos.z, now, burstSeq++, dirX, dirY, dirZ);
            burst.build(mc.player.getHeight(), density);
            bursts.add(burst);
            lastBurstPos = playerPos;

            if (bursts.size() > 64) {
                bursts.remove(0);
            }
        }
    }

    public static void onRender(MatrixStack matrices, Camera camera, float tickDelta) {
        if (!isEnabled()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || camera == null) return;

        boolean show1st = ClientData.moduleStates.getOrDefault("Trail Show 1st Person",
                LexoraGui.moduleStates.getOrDefault("Trail Show 1st Person", false));
        if (!show1st && mc.options.getPerspective().isFirstPerson()) {
            return;
        }

        String mode = getMode();
        if ("Обычный".equalsIgnoreCase(mode)) {
            renderNormalTrail(matrices, camera, tickDelta);
        } else {
            renderShardsTrail(matrices, camera, tickDelta);
        }
    }

    // ==========================================
    // РЕЖИМ 1: "ОБЫЧНЫЙ" (Гладкая 3D лента + Bloom Quads)
    // ==========================================
    private static void renderNormalTrail(MatrixStack matrices, Camera camera, float tickDelta) {
        if (points.size() < 2) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        long now = System.currentTimeMillis();
        long lifetime = Math.max(100L, Math.round(getTrailLength() * 60.0));
        float size = getTrailSize();
        Vec3d camPos = camera.getPos();

        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SrcFactor.SRC_ALPHA,
                GlStateManager.DstFactor.ONE, // Красивое аддитивное свечение
                GlStateManager.SrcFactor.ZERO,
                GlStateManager.DstFactor.ONE
        );
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        Matrix4f mat = matrices.peek().getPositionMatrix();
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);

        float ribbonHeight = size * 0.8f;
        boolean hasVertices = false;

        // 1. Двусторонняя лента
        for (int i = 0; i < points.size() - 1; i++) {
            TailPoint p1 = points.get(i);
            TailPoint p2 = points.get(i + 1);

            long age1 = now - p1.spawnMs;
            long age2 = now - p2.spawnMs;
            if (age1 > lifetime || age2 > lifetime) continue;

            float prog1 = MathHelper.clamp((float) age1 / (float) lifetime, 0.0f, 1.0f);
            float prog2 = MathHelper.clamp((float) age2 / (float) lifetime, 0.0f, 1.0f);

            float alpha1 = (1.0f - prog1) * Math.min((float) age1 / 80.0f, 1.0f);
            float alpha2 = (1.0f - prog2) * Math.min((float) age2 / 80.0f, 1.0f);

            int col1 = getColor(i, alpha1);
            int col2 = getColor(i + 1, alpha2);

            float x1 = (float) (p1.pos.x - camPos.x);
            float y1 = (float) (p1.pos.y - camPos.y);
            float z1 = (float) (p1.pos.z - camPos.z);

            float x2 = (float) (p2.pos.x - camPos.x);
            float y2 = (float) (p2.pos.y - camPos.y);
            float z2 = (float) (p2.pos.z - camPos.z);

            float h1 = ribbonHeight * (1.0f - prog1 * 0.4f);
            float h2 = ribbonHeight * (1.0f - prog2 * 0.4f);

            // Лицевая сторона
            buffer.vertex(mat, x1, y1 - h1 * 0.5f, z1).color(col1);
            buffer.vertex(mat, x1, y1 + h1 * 0.5f, z1).color(col1);
            buffer.vertex(mat, x2, y2 + h2 * 0.5f, z2).color(col2);
            buffer.vertex(mat, x2, y2 - h2 * 0.5f, z2).color(col2);

            // Обратная сторона
            buffer.vertex(mat, x2, y2 - h2 * 0.5f, z2).color(col2);
            buffer.vertex(mat, x2, y2 + h2 * 0.5f, z2).color(col2);
            buffer.vertex(mat, x1, y1 + h1 * 0.5f, z1).color(col1);
            buffer.vertex(mat, x1, y1 - h1 * 0.5f, z1).color(col1);
            hasVertices = true;
        }

        BuiltBuffer built = buffer.endNullable();
        if (hasVertices && built != null) {
            BufferRenderer.drawWithGlobalProgram(built);
        }

        // 2. Мягкие частицы свечения (Billboards) вдоль точек следа
        RenderSystem.setShader(ShaderProgramKeys.POSITION_TEX_COLOR);
        RenderSystem.setShaderTexture(0, BLOOM_TEX);
        BufferBuilder texBuffer = tessellator.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        boolean hasTexVertices = false;

        Quaternionf camRot = camera.getRotation();
        Vector3f right = camRot.transform(new Vector3f(1.0f, 0.0f, 0.0f));
        Vector3f up = camRot.transform(new Vector3f(0.0f, 1.0f, 0.0f));
        float pSize = size * 0.45f;

        for (int i = 0; i < points.size(); i++) {
            TailPoint p = points.get(i);
            long age = now - p.spawnMs;
            if (age > lifetime) continue;

            float prog = MathHelper.clamp((float) age / (float) lifetime, 0.0f, 1.0f);
            float alpha = (1.0f - prog) * Math.min((float) age / 80.0f, 1.0f) * 0.85f;
            if (alpha <= 0.01f) continue;

            int col = getColor(i, alpha);
            float px = (float) (p.pos.x - camPos.x);
            float py = (float) (p.pos.y - camPos.y);
            float pz = (float) (p.pos.z - camPos.z);

            float rx = right.x() * pSize;
            float ry = right.y() * pSize;
            float rz = right.z() * pSize;
            float ux = up.x() * pSize;
            float uy = up.y() * pSize;
            float uz = up.z() * pSize;

            texBuffer.vertex(mat, px - rx - ux, py - ry - uy, pz - rz - uz).texture(0.0f, 1.0f).color(col);
            texBuffer.vertex(mat, px + rx - ux, py + ry - uy, pz + rz - uz).texture(1.0f, 1.0f).color(col);
            texBuffer.vertex(mat, px + rx + ux, py + ry + uy, pz + rz + uz).texture(1.0f, 0.0f).color(col);
            texBuffer.vertex(mat, px - rx + ux, py - ry + uy, pz - rz + uz).texture(0.0f, 0.0f).color(col);
            hasTexVertices = true;
        }

        BuiltBuffer texBuilt = texBuffer.endNullable();
        if (hasTexVertices && texBuilt != null) {
            BufferRenderer.drawWithGlobalProgram(texBuilt);
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    // ==========================================
    // РЕЖИМ 2: "ОСКОЛКИ" (Kimiko Shards, Ribbons, Sparks)
    // ==========================================
    private static void renderShardsTrail(MatrixStack matrices, Camera camera, float tickDelta) {
        long now = System.currentTimeMillis();
        long lifetime = (long) (getTrailLength() * 50.0f);
        bursts.removeIf(b -> (now - b.spawnMs) > lifetime);
        if (bursts.isEmpty()) return;

        Vec3d camPos = camera.getPos();
        Matrix4f mat = matrices.peek().getPositionMatrix();

        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SrcFactor.SRC_ALPHA,
                GlStateManager.DstFactor.ONE, // Аддитивный оверлей
                GlStateManager.SrcFactor.ZERO,
                GlStateManager.DstFactor.ONE
        );
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        boolean hasVertices = false;

        float alphaMult = getShardsAlpha();
        float blurLength = 0.5f + getShardsLength() * 0.08f;
        boolean enableSparks = isShardsSparks();
        String spawnType = getShardsSpawnType();
        boolean spawnShards = "Осколки".equalsIgnoreCase(spawnType) || "Оба".equalsIgnoreCase(spawnType);
        boolean spawnRibbons = "Линии".equalsIgnoreCase(spawnType) || "Оба".equalsIgnoreCase(spawnType);

        Quaternionf camRot = camera.getRotation();
        Vector3f right = camRot.transform(new Vector3f(1.0f, 0.0f, 0.0f));
        Vector3f up = camRot.transform(new Vector3f(0.0f, 1.0f, 0.0f));

        for (ScarBurst burst : bursts) {
            float burstAge = (float) (now - burst.spawnMs) / (float) lifetime;
            float fadeIn = MathHelper.clamp(burstAge / 0.15f, 0.0f, 1.0f);
            float fadeOut = 1.0f - MathHelper.clamp((burstAge - 0.55f) / 0.45f, 0.0f, 1.0f);
            float burstAlpha = fadeIn * fadeOut;
            if (burstAlpha <= 0.01f) continue;

            float curveProgress = burstAge * burstAge * 0.5f;
            float bx = (float) (burst.x - camPos.x) - burst.dirX * curveProgress;
            float by = (float) (burst.y - camPos.y);
            float bz = (float) (burst.z - camPos.z) - burst.dirZ * curveProgress;

            // 1. Осколки (Кристальные изогнутые лучи)
            if (spawnShards) {
                for (Shard shard : burst.shards) {
                    float sx = bx + shard.ox;
                    float sy = by + shard.oy;
                    float sz = bz + shard.oz;

                    float distCam = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
                    float camFade = MathHelper.clamp((distCam - blurLength - 0.2f) / 1.0f, 0.0f, 1.0f);
                    if (camFade <= 0.0f) continue;

                    float finalAlpha = MathHelper.clamp(burstAlpha * alphaMult * camFade * shard.heroMul, 0.0f, 1.0f);
                    int col = getColor(shard.colorIndex, finalAlpha);
                    col = applyTint(col, getShardsTint() / 100.0f);

                    float shardLen = blurLength * shard.sizeMul;
                    emitBeamQuads(buffer, mat, shard, sx, sy, sz, shardLen, col);
                    hasVertices = true;

                    // Спарки (звёздные искры вокруг осколка)
                    if (enableSparks && shard.sparks != null) {
                        for (Spark spark : shard.sparks) {
                            emitSparkQuads(buffer, mat, spark, right, up, sx, sy, sz, burst.dirX, burst.dirZ, burstAge, now, alphaMult, burstAlpha * camFade);
                            hasVertices = true;
                        }
                    }
                }
            }

            // 2. Линии (Шлейфы-ленты)
            if (spawnRibbons) {
                float ribbonGrow = MathHelper.clamp(burstAge / 0.3f, 0.0f, 1.0f);
                for (Ribbon ribbon : burst.ribbons) {
                    float ry = by + ribbon.royOff;
                    float rLen = blurLength * ribbon.lenFactor * ribbon.speedScale * ribbonGrow;
                    float rHalfW = ribbon.halfWBase * (0.5f + 0.5f * ribbonGrow);

                    float distCam = (float) Math.sqrt(bx * bx + ry * ry + bz * bz);
                    float camFade = MathHelper.clamp((distCam - rLen - 0.3f) / 1.0f, 0.0f, 1.0f);
                    if (camFade <= 0.0f) continue;

                    float finalAlpha = MathHelper.clamp(burstAlpha * alphaMult * 0.65f * camFade, 0.0f, 1.0f);
                    int col = getColor(ribbon.colorIndex, finalAlpha);
                    col = applyTint(col, getShardsTint() / 100.0f);

                    emitRibbonQuads(buffer, mat, ribbon, bx, ry, bz, rLen, rHalfW, col);
                    hasVertices = true;
                }
            }
        }

        BuiltBuffer built = buffer.endNullable();
        if (hasVertices && built != null) {
            BufferRenderer.drawWithGlobalProgram(built);
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    // ==========================================
    // РЕНДЕР КРИСТАЛЬНОГО ЛУЧА (BEAM)
    // ==========================================
    private static void emitBeamQuads(BufferBuilder buffer, Matrix4f mat, Shard shard, float x, float y, float z, float len, int color) {
        float prevX = 0, prevY = 0, prevZ = 0;
        for (int i = 0; i <= 3; i++) {
            float span = ((float) i / 3.0f - 0.5f) * 2.0f * len;
            float bow = BEAM_BOW[i];
            float curX = x + shard.bdx * span + shard.curveX * bow;
            float curY = y + shard.bdy * span + shard.curveY * bow;
            float curZ = z + shard.bdz * span + shard.curveZ * bow;

            if (i > 0) {
                float midX = (prevX + curX) * 0.5f;
                float midY = (prevY + curY) * 0.5f;
                float midZ = (prevZ + curZ) * 0.5f;
                float halfLenX = (curX - prevX) * 0.5f;
                float halfLenY = (curY - prevY) * 0.5f;
                float halfLenZ = (curZ - prevZ) * 0.5f;

                float wx = shard.beamE1x * shard.wd;
                float wz = shard.beamE1z * shard.wd;
                float wy = shard.wd;

                // Квад 1: Горизонтальный срез
                buffer.vertex(mat, midX - halfLenX - wx, midY - halfLenY, midZ - halfLenZ - wz).color(color);
                buffer.vertex(mat, midX - halfLenX + wx, midY - halfLenY, midZ - halfLenZ + wz).color(color);
                buffer.vertex(mat, midX + halfLenX + wx, midY + halfLenY, midZ + halfLenZ + wz).color(color);
                buffer.vertex(mat, midX + halfLenX - wx, midY + halfLenY, midZ + halfLenZ - wz).color(color);

                // Квад 2: Вертикальный срез (создает объемный крест)
                buffer.vertex(mat, midX - halfLenX, midY - halfLenY - wy, midZ - halfLenZ).color(color);
                buffer.vertex(mat, midX - halfLenX, midY - halfLenY + wy, midZ - halfLenZ).color(color);
                buffer.vertex(mat, midX + halfLenX, midY + halfLenY + wy, midZ + halfLenZ).color(color);
                buffer.vertex(mat, midX + halfLenX, midY + halfLenY - wy, midZ + halfLenZ).color(color);
            }
            prevX = curX;
            prevY = curY;
            prevZ = curZ;
        }
    }

    // ==========================================
    // РЕНДЕР ИЗВИВАЮЩЕЙСЯ ЛЕНТЫ (RIBBON)
    // ==========================================
    private static void emitRibbonQuads(BufferBuilder buffer, Matrix4f mat, Ribbon ribbon, float x, float y, float z, float len, float halfW, int color) {
        float prevX = 0, prevY = 0, prevZ = 0, prevW = 0;
        boolean hasPrev = false;

        for (int i = 0; i <= 14; i++) {
            float dist = ribbon.sVals[i] * len;
            float curX = x + ribbon.bdx * dist + ribbon.e1x * ribbon.swayOff[i];
            float curY = y + ribbon.bdy * dist + ribbon.liftOff[i];
            float curZ = z + ribbon.bdz * dist + ribbon.e1z * ribbon.swayOff[i];
            float curW = halfW * ribbon.taper[i];

            if (hasPrev) {
                float segX = curX - prevX;
                float segY = curY - prevY;
                float segZ = curZ - prevZ;
                float segLen = (float) Math.sqrt(segX * segX + segY * segY + segZ * segZ);
                if (segLen < 1.0E-4f) segLen = 1.0f;

                // Нормаль к направлению сегмента (перпендикуляр)
                float nx = -segZ / segLen;
                float nz = segX / segLen;

                buffer.vertex(mat, prevX - nx * prevW, prevY, prevZ - nz * prevW).color(color);
                buffer.vertex(mat, prevX + nx * prevW, prevY, prevZ + nz * prevW).color(color);
                buffer.vertex(mat, curX + nx * curW, curY, curZ + nz * curW).color(color);
                buffer.vertex(mat, curX - nx * curW, curY, curZ - nz * curW).color(color);
            }

            prevX = curX;
            prevY = curY;
            prevZ = curZ;
            prevW = curW;
            hasPrev = true;
        }
    }

    // ==========================================
    // РЕНДЕР ИСКРЫ (SPARK)
    // ==========================================
    private static void emitSparkQuads(BufferBuilder buffer, Matrix4f mat, Spark spark, Vector3f right, Vector3f up,
                                       float sx, float sy, float sz, float dirX, float dirZ,
                                       float burstAge, long now, float alphaMult, float camAlpha) {
        float orbitR = spark.orbRBase * (0.85f + burstAge * 0.25f);
        float timeSec = (float) ((now % 100000L) / 1000.0);
        float angle = timeSec * spark.speed + spark.phase;
        float cosA = (float) Math.cos(angle);
        float sinA = (float) Math.sin(angle);

        float ox = (spark.px0 * cosA + spark.qx * sinA) * orbitR;
        float oy = (spark.py0 * cosA + spark.qy * sinA) * orbitR;
        float oz = (spark.pz0 * cosA + spark.qz * sinA) * orbitR;

        float px = sx + ox - dirX * burstAge * burstAge * 0.4f;
        float py = sy + oy;
        float pz = sz + oz - dirZ * burstAge * burstAge * 0.4f;

        float shimmer = 0.8f + 0.2f * (float) Math.sin(timeSec * spark.shimFreq + spark.shimPhase);
        float finalAlpha = MathHelper.clamp(camAlpha * alphaMult * shimmer, 0.0f, 1.0f);
        if (finalAlpha <= 0.02f) return;

        int sparkCol = getColor(spark.hueOff, finalAlpha);
        float szSpark = spark.size;

        float rx = right.x() * szSpark;
        float ry = right.y() * szSpark;
        float rz = right.z() * szSpark;
        float ux = up.x() * szSpark;
        float uy = up.y() * szSpark;
        float uz = up.z() * szSpark;

        // Основной ромбик
        buffer.vertex(mat, px - rx, py - ry, pz - rz).color(sparkCol);
        buffer.vertex(mat, px + ux, py + uy, pz + uz).color(sparkCol);
        buffer.vertex(mat, px + rx, py + ry, pz + rz).color(sparkCol);
        buffer.vertex(mat, px - ux, py - uy, pz - uz).color(sparkCol);
    }

    // ==========================================
    // ЦВЕТА И УТИЛИТЫ
    // ==========================================
    private static int getColor(int index, float alpha) {
        String colorMode = ClientData.modeSettings.getOrDefault("Trail Color Mode",
                LexoraGui.modeSettings.getOrDefault("Trail Color Mode", "Theme"));

        int rgb;
        if ("Rainbow".equalsIgnoreCase(colorMode) || "Радуга".equalsIgnoreCase(colorMode)) {
            float hue = ((System.currentTimeMillis() / 10L + index * 8L) % 360L) / 360.0f;
            rgb = Color.HSBtoRGB(hue, 0.85f, 1.0f) & 0xFFFFFF;
        } else if ("Custom".equalsIgnoreCase(colorMode) || "Свой".equalsIgnoreCase(colorMode)) {
            float[] hsv = ClientData.colorSettings.getOrDefault("Trail Custom Color",
                    LexoraGui.colorSettings.getOrDefault("Trail Custom Color", new float[]{0f, 1f, 1f}));
            rgb = Color.HSBtoRGB(hsv[0], hsv[1], hsv[2]) & 0xFFFFFF;
        } else {
            rgb = LexoraGui.getThemeColor((float) index * 0.035f);
        }

        int a = Math.round(MathHelper.clamp(alpha, 0.0f, 1.0f) * 255.0f);
        return (a << 24) | rgb;
    }

    private static int applyTint(int color, float tint) {
        if (tint >= 0.999f) return color;
        int a = (color >>> 24) & 0xFF;
        int r = (color >>> 16) & 0xFF;
        int g = (color >>> 8) & 0xFF;
        int b = color & 0xFF;

        float whiteMix = 1.0f - tint;
        r = Math.round(r + (255 - r) * whiteMix);
        g = Math.round(g + (255 - g) * whiteMix);
        b = Math.round(b + (255 - b) * whiteMix);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static boolean isEnabled() {
        return ClientData.moduleStates.getOrDefault("Trails",
                LexoraGui.moduleStates.getOrDefault("Trails", false));
    }

    private static String getMode() {
        return ClientData.modeSettings.getOrDefault("Trail Mode",
                LexoraGui.modeSettings.getOrDefault("Trail Mode", "Обычный"));
    }

    private static float getTrailLength() {
        return ClientData.numSettings.getOrDefault("Trail Length",
                LexoraGui.numSettings.getOrDefault("Trail Length", 25.0f));
    }

    private static float getTrailSize() {
        return ClientData.numSettings.getOrDefault("Trail Size",
                LexoraGui.numSettings.getOrDefault("Trail Size", 0.55f));
    }

    private static String getShardsSpawnType() {
        return ClientData.modeSettings.getOrDefault("Trail Shards Spawn",
                LexoraGui.modeSettings.getOrDefault("Trail Shards Spawn", "Осколки"));
    }

    private static float getShardsLength() {
        return ClientData.numSettings.getOrDefault("Trail Shards Length",
                LexoraGui.numSettings.getOrDefault("Trail Shards Length", 3.0f));
    }

    private static float getShardsDensity() {
        return ClientData.numSettings.getOrDefault("Trail Shards Density",
                LexoraGui.numSettings.getOrDefault("Trail Shards Density", 6.0f));
    }

    private static float getShardsAlpha() {
        return ClientData.numSettings.getOrDefault("Trail Shards Alpha",
                LexoraGui.numSettings.getOrDefault("Trail Shards Alpha", 0.7f));
    }

    private static float getShardsTint() {
        return ClientData.numSettings.getOrDefault("Trail Shards Tint",
                LexoraGui.numSettings.getOrDefault("Trail Shards Tint", 100.0f));
    }

    private static boolean isShardsSparks() {
        return ClientData.moduleStates.getOrDefault("Trail Shards Sparks",
                LexoraGui.moduleStates.getOrDefault("Trail Shards Sparks", true));
    }

    // ==========================================
    // ВНУТРЕННИЕ КЛАССЫ СИСТЕМЫ ОСКОЛКОВ
    // ==========================================
    public static class ScarBurst {
        public final double x, y, z;
        public final long spawnMs;
        public final long seq;
        public final float dirX, dirY, dirZ;
        public final List<Shard> shards = new ArrayList<>();
        public final List<Ribbon> ribbons = new ArrayList<>();

        public ScarBurst(double x, double y, double z, long spawnMs, long seq, float dirX, float dirY, float dirZ) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.spawnMs = spawnMs;
            this.seq = seq;
            this.dirX = dirX;
            this.dirY = dirY;
            this.dirZ = dirZ;
        }

        public void build(float playerHeight, float density) {
            int numShards = Math.max(2, Math.min(8, Math.round(density)));
            for (int i = 0; i < numShards; i++) {
                Shard shard = new Shard();
                shard.ox = (RANDOM.nextFloat() - 0.5f) * 0.7f;
                shard.oy = RANDOM.nextFloat() * playerHeight;
                shard.oz = (RANDOM.nextFloat() - 0.5f) * 0.7f;

                shard.bdx = -dirX * 0.7f + (RANDOM.nextFloat() - 0.5f) * 0.5f;
                shard.bdy = -dirY * 0.3f + (RANDOM.nextFloat() - 0.5f) * 0.4f;
                shard.bdz = -dirZ * 0.7f + (RANDOM.nextFloat() - 0.5f) * 0.5f;

                shard.beamE1x = -shard.bdz;
                shard.beamE1z = shard.bdx;

                shard.curveX = (RANDOM.nextFloat() - 0.5f) * 0.25f;
                shard.curveY = (RANDOM.nextFloat() - 0.3f) * 0.25f;
                shard.curveZ = (RANDOM.nextFloat() - 0.5f) * 0.25f;

                shard.wd = 0.04f + RANDOM.nextFloat() * 0.03f;
                shard.sizeMul = 0.8f + RANDOM.nextFloat() * 0.5f;
                shard.heroMul = 1.0f;
                shard.colorIndex = (int) (seq * 15 + i * 25);

                int numSparks = 2 + RANDOM.nextInt(3);
                shard.sparks = new Spark[numSparks];
                for (int s = 0; s < numSparks; s++) {
                    Spark spark = new Spark();
                    spark.orbRBase = 0.12f + RANDOM.nextFloat() * 0.22f;
                    spark.speed = 2.5f + RANDOM.nextFloat() * 3.5f;
                    spark.phase = RANDOM.nextFloat() * 6.283f;
                    spark.shimFreq = 5.0f + RANDOM.nextFloat() * 8.0f;
                    spark.shimPhase = RANDOM.nextFloat() * 6.283f;
                    spark.size = 0.035f + RANDOM.nextFloat() * 0.03f;
                    spark.px0 = (RANDOM.nextFloat() - 0.5f);
                    spark.py0 = (RANDOM.nextFloat() - 0.5f);
                    spark.pz0 = (RANDOM.nextFloat() - 0.5f);
                    spark.qx = (RANDOM.nextFloat() - 0.5f);
                    spark.qy = (RANDOM.nextFloat() - 0.5f);
                    spark.qz = (RANDOM.nextFloat() - 0.5f);
                    spark.hueOff = shard.colorIndex + s * 10;
                    shard.sparks[s] = spark;
                }

                shards.add(shard);
            }

            int numRibbons = Math.max(1, Math.round(density * 0.5f));
            for (int r = 0; r < numRibbons; r++) {
                Ribbon ribbon = new Ribbon();
                ribbon.royOff = RANDOM.nextFloat() * playerHeight * 0.7f;
                ribbon.lenFactor = 0.9f + RANDOM.nextFloat() * 0.5f;
                ribbon.speedScale = 0.7f + RANDOM.nextFloat() * 0.4f;
                ribbon.halfWBase = 0.035f + RANDOM.nextFloat() * 0.025f;

                ribbon.bdx = -dirX * 0.8f + (RANDOM.nextFloat() - 0.5f) * 0.3f;
                ribbon.bdy = (RANDOM.nextFloat() - 0.5f) * 0.2f;
                ribbon.bdz = -dirZ * 0.8f + (RANDOM.nextFloat() - 0.5f) * 0.3f;
                ribbon.e1x = -ribbon.bdz;
                ribbon.e1z = ribbon.bdx;
                ribbon.colorIndex = (int) (seq * 15 + r * 35);

                for (int i = 0; i <= 14; i++) {
                    float t = (float) i / 14.0f;
                    ribbon.sVals[i] = t;
                    ribbon.swayOff[i] = (float) Math.sin(t * Math.PI * 2.0) * 0.07f;
                    ribbon.liftOff[i] = (float) Math.sin(t * Math.PI) * 0.05f;
                    ribbon.taper[i] = (float) Math.sin(t * Math.PI);
                }

                ribbons.add(ribbon);
            }
        }
    }

    public static class Shard {
        public float ox, oy, oz;
        public float bdx, bdy, bdz;
        public float beamE1x, beamE1z;
        public float curveX, curveY, curveZ;
        public float wd;
        public float sizeMul;
        public float heroMul;
        public int colorIndex;
        public Spark[] sparks;
    }

    public static class Ribbon {
        public float royOff;
        public float lenFactor;
        public float speedScale;
        public float halfWBase;
        public float bdx, bdy, bdz;
        public float e1x, e1z;
        public int colorIndex;
        public final float[] sVals = new float[15];
        public final float[] swayOff = new float[15];
        public final float[] liftOff = new float[15];
        public final float[] taper = new float[15];
    }

    public static class Spark {
        public float px0, py0, pz0;
        public float qx, qy, qz;
        public float orbRBase;
        public float speed;
        public float phase;
        public float shimFreq;
        public float shimPhase;
        public float size;
        public int hueOff;
    }
}