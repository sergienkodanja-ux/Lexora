package com.lexoravisauls.client.modules;

import com.lexoravisauls.client.core.ClientData;
import com.lexoravisauls.client.gui.LexoraGui;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.*;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.awt.Color;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

public class HitBubble {
    private static final Identifier HITB_TEX = Identifier.of("lexoravisauls", "textures/gui/hitb.png");
    private static final Identifier HITB1_TEX = Identifier.of("lexoravisauls", "textures/gui/hitb1.png");

    private static final List<Bubble> bubbles = new CopyOnWriteArrayList<>();

    public static class Bubble {
        public final Vec3d pos;
        public final Vec3d hitDir;
        public final long startTime;
        public final float lifetime;
        public final float size;
        public final float speed;
        public final float initialAngle;
        public final float spinDirection;
        public final String mode;
        public final String orientation;
        public final boolean isCrit;

        public Bubble(Vec3d pos, Vec3d hitDir, float lifetime, float size, float speed, String mode, String orientation, boolean isCrit) {
            this.pos = pos;
            this.hitDir = hitDir;
            this.startTime = System.currentTimeMillis();
            this.lifetime = lifetime;
            this.size = size;
            this.speed = speed;
            this.initialAngle = (float) (Math.random() * 360.0);
            this.spinDirection = Math.random() < 0.5 ? 1.0f : -1.0f;
            this.mode = mode;
            this.orientation = orientation;
            this.isCrit = isCrit;
        }
    }

    private static Identifier getTextureForMode(String mode) {
        if (mode == null) return HITB_TEX;
        String m = mode.trim().toLowerCase();
        if (m.contains("2") || m.contains("hitb1")) {
            return HITB1_TEX;
        }
        return HITB_TEX;
    }

    public static void onHit(Entity target, boolean isCrit) {
        if (target == null) return;
        boolean enabled = ClientData.moduleStates.getOrDefault("Hit Bubble",
                          LexoraGui.moduleStates.getOrDefault("Hit Bubble", false));
        if (!enabled) return;

        boolean onlyCrit = ClientData.moduleStates.getOrDefault("Hit Bubble Only Crit",
                           LexoraGui.moduleStates.getOrDefault("Hit Bubble Only Crit", false));
        if (onlyCrit && !isCrit) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        Vec3d eyePos = mc.player != null ? mc.player.getEyePos() : target.getPos().add(0, target.getHeight() * 0.5, 0);

        // Точная точка удара на внешней поверхности хитбокса цели (где пришелся удар)
        Vec3d hitPos = getExactHitSurfacePos(target, mc);

        // Вектор направления удара (от игрока к цели)
        Vec3d hitDir = hitPos.subtract(eyePos);
        if (hitDir.lengthSquared() > 0.0001) {
            hitDir = hitDir.normalize();
        } else {
            hitDir = new Vec3d(0, 0, 1);
        }

        String mode = ClientData.modeSettings.getOrDefault("Hit Bubble Mode",
                      LexoraGui.modeSettings.getOrDefault("Hit Bubble Mode", "Hit 1"));
        String orientation = ClientData.modeSettings.getOrDefault("Hit Bubble Orientation",
                             LexoraGui.modeSettings.getOrDefault("Hit Bubble Orientation", "Billboard"));
        float size = ClientData.numSettings.getOrDefault("Hit Bubble Size",
                     LexoraGui.numSettings.getOrDefault("Hit Bubble Size", 1.2f));
        float speed = ClientData.numSettings.getOrDefault("Hit Bubble Speed",
                      LexoraGui.numSettings.getOrDefault("Hit Bubble Speed", 3.0f));
        float lifetime = ClientData.numSettings.getOrDefault("Hit Bubble Lifetime",
                         LexoraGui.numSettings.getOrDefault("Hit Bubble Lifetime", 0.6f));

        bubbles.add(new Bubble(hitPos, hitDir, lifetime, size, speed, mode, orientation, isCrit));
    }

    private static Vec3d getExactHitSurfacePos(Entity target, MinecraftClient mc) {
        if (target == null) return Vec3d.ZERO;

        Box box = target.getBoundingBox();

        // 1. Точная точка из луча прицела игрока (crosshairTarget в момент удара)
        if (mc != null && mc.crosshairTarget instanceof EntityHitResult ehr) {
            if (ehr.getEntity() == target) {
                Vec3d hit = ehr.getPos();
                Vec3d eye = mc.player != null ? mc.player.getEyePos() : hit;
                Vec3d outDir = eye.subtract(hit);
                if (outDir.lengthSquared() > 0.0001) {
                    outDir = outDir.normalize();
                } else {
                    outDir = new Vec3d(0, 0, 1);
                }
                // Выносим точку наружу от поверхности цели, чтобы не было внутри
                return hit.add(outDir.multiply(0.08));
            }
        }

        // 2. Рейкаст взгляда игрока по хитбоксу цели
        if (mc != null && mc.player != null) {
            Vec3d eye = mc.player.getEyePos();
            Vec3d look = mc.player.getRotationVec(1.0f);
            Vec3d reach = eye.add(look.multiply(6.0));
            Optional<Vec3d> optHit = box.raycast(eye, reach);
            if (optHit.isPresent()) {
                Vec3d hit = optHit.get();
                Vec3d outDir = eye.subtract(hit).normalize();
                return hit.add(outDir.multiply(0.08));
            }

            // 3. Рейкаст от глаз игрока к центру хитбокса цели
            Vec3d center = box.getCenter();
            Optional<Vec3d> centerHit = box.raycast(eye, center);
            if (centerHit.isPresent()) {
                Vec3d hit = centerHit.get();
                Vec3d outDir = eye.subtract(hit).normalize();
                return hit.add(outDir.multiply(0.08));
            }
        }

        // 4. Запасная внешняя точка на стороне хитбокса, обращенной к атакующему
        Vec3d center = box.getCenter();
        Vec3d eye = (mc != null && mc.player != null) ? mc.player.getEyePos() : center.add(0, 0, 1);
        Vec3d toEye = eye.subtract(center);
        if (toEye.lengthSquared() > 0.0001) {
            toEye = toEye.normalize();
        } else {
            toEye = new Vec3d(0, 0, 1);
        }

        double halfX = (box.maxX - box.minX) * 0.5;
        double halfY = (box.maxY - box.minY) * 0.5;
        double halfZ = (box.maxZ - box.minZ) * 0.5;

        return center.add(
                toEye.x * (halfX + 0.08),
                toEye.y * Math.min(halfY, 0.4),
                toEye.z * (halfZ + 0.08)
        );
    }

    public static void render(MatrixStack matrices, Camera camera, float tickDelta) {
        boolean enabled = ClientData.moduleStates.getOrDefault("Hit Bubble",
                          LexoraGui.moduleStates.getOrDefault("Hit Bubble", false));
        if (!enabled || bubbles.isEmpty()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null) return;

        long currentTime = System.currentTimeMillis();
        bubbles.removeIf(b -> (currentTime - b.startTime) / 1000.0f >= b.lifetime);
        if (bubbles.isEmpty()) return;

        Vec3d camPos = camera.getPos();

        // Группировка пузырей по текстуре
        Map<Identifier, List<Bubble>> textureGroups = new HashMap<>();
        for (Bubble b : bubbles) {
            Identifier tex = getTextureForMode(b.mode);
            textureGroups.computeIfAbsent(tex, k -> new ArrayList<>()).add(b);
        }

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        RenderSystem.setShader(ShaderProgramKeys.POSITION_TEX_COLOR);

        for (Map.Entry<Identifier, List<Bubble>> entry : textureGroups.entrySet()) {
            RenderSystem.setShaderTexture(0, entry.getKey());
            BufferBuilder buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
            boolean hasVertices = false;

            for (Bubble bubble : entry.getValue()) {
                float ageSeconds = (currentTime - bubble.startTime) / 1000.0f;
                float progress = Math.min(1.0f, ageSeconds / bubble.lifetime);

                // 1. Плавная анимация появления (ease-out cubic pop-in)
                float appearT = Math.min(1.0f, progress / 0.18f);
                float scaleIn = 1.0f - (1.0f - appearT) * (1.0f - appearT) * (1.0f - appearT);
                float currentScale = bubble.size * scaleIn * (1.0f + 0.15f * progress);

                // 2. Плавная анимация исчезновения (fade-out smoothstep)
                float alphaIn = Math.min(1.0f, progress / 0.12f);
                float alphaOut = progress > 0.55f ? Math.max(0.0f, (1.0f - progress) / 0.45f) : 1.0f;
                alphaOut = alphaOut * alphaOut * (3.0f - 2.0f * alphaOut);
                float alpha = alphaIn * alphaOut * 0.95f;
                if (alpha <= 0.01f) continue;

                // 3. Плавное кружение (скорость из GUI)
                float currentAngle = bubble.initialAngle + bubble.spinDirection * (ageSeconds * bubble.speed * 120.0f);

                // 4. Цвет (Theme или Custom)
                int color = getBubbleColor(progress);
                float r = ((color >> 16) & 0xFF) / 255.0f;
                float g = ((color >> 8) & 0xFF) / 255.0f;
                float b = (color & 0xFF) / 255.0f;

                // Вектор к камере для микро-смещения наружу, чтобы квад никогда не пересекался с моделью
                Vec3d toCam = camPos.subtract(bubble.pos);
                if (toCam.lengthSquared() > 0.001) {
                    toCam = toCam.normalize();
                } else {
                    toCam = new Vec3d(0, 0, 1);
                }

                matrices.push();
                matrices.translate(
                        bubble.pos.x - camPos.x + toCam.x * 0.06,
                        bubble.pos.y - camPos.y + toCam.y * 0.06,
                        bubble.pos.z - camPos.z + toCam.z * 0.06
                );

                if ("Flat".equalsIgnoreCase(bubble.orientation)) {
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
                } else if ("Impact Angle".equalsIgnoreCase(bubble.orientation) && bubble.hitDir.lengthSquared() > 0.001) {
                    double dx = bubble.hitDir.x;
                    double dy = bubble.hitDir.y;
                    double dz = bubble.hitDir.z;
                    double horiz = Math.sqrt(dx * dx + dz * dz);
                    float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                    float pitch = (float) Math.toDegrees(Math.atan2(dy, horiz));
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yaw));
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitch));
                } else {
                    // Billboard (лицом к камере)
                    matrices.multiply(camera.getRotation());
                }

                // Вращение по оси Z вокруг центра
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(currentAngle));
                matrices.scale(currentScale, currentScale, currentScale);

                Matrix4f mat = matrices.peek().getPositionMatrix();
                float half = 0.5f;

                buffer.vertex(mat, -half, -half, 0.0f).texture(0.0f, 1.0f).color(r, g, b, alpha);
                buffer.vertex(mat, -half,  half, 0.0f).texture(0.0f, 0.0f).color(r, g, b, alpha);
                buffer.vertex(mat,  half,  half, 0.0f).texture(1.0f, 0.0f).color(r, g, b, alpha);
                buffer.vertex(mat,  half, -half, 0.0f).texture(1.0f, 1.0f).color(r, g, b, alpha);

                matrices.pop();
                hasVertices = true;
            }

            BuiltBuffer built = buffer.endNullable();
            if (hasVertices && built != null) {
                BufferRenderer.drawWithGlobalProgram(built);
            }
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static int getBubbleColor(float progress) {
        String colorMode = ClientData.modeSettings.getOrDefault("Hit Bubble Color Mode",
                           LexoraGui.modeSettings.getOrDefault("Hit Bubble Color Mode", "Theme"));
        if ("Custom".equalsIgnoreCase(colorMode)) {
            float[] c = ClientData.colorSettings.getOrDefault("Hit Bubble Custom Color",
                        LexoraGui.colorSettings.getOrDefault("Hit Bubble Custom Color", new float[]{0.6f, 0.8f, 1.0f}));
            return Color.HSBtoRGB(c[0], c[1], c[2]) & 0xFFFFFF;
        }
        return LexoraGui.getThemeColor(progress * 0.5f);
    }
}
