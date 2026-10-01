package com.lexoravisauls.client.gui.modern;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.*;
import org.joml.Matrix4f;

public class LiquidGlassPipeline {

    private static final LiquidGlassPipeline INSTANCE = new LiquidGlassPipeline();
    public static final float[] NO_CUTS = {0f, 0f, 0f, 0f};

    public static LiquidGlassPipeline getInstance() {
        return INSTANCE;
    }

    public void drawGlassBlur(float x, float y, float width, float height,
                              float alpha, float[] radii, float[] cutSizes, int tintColor,
                              float distortion, float waveSize, float edgeLight, float shine) {
        drawGlassBlur(new Matrix4f(), x, y, width, height, alpha, radii, cutSizes, tintColor, distortion, waveSize, edgeLight, shine);
    }

    public void drawGlassBlur(float x1, float y1, float width1, float height1,
                              float x2, float y2, float width2, float height2,
                              float alpha, float[] radii, float[] cutSizes, int tintColor,
                              float distortion, float waveSize, float edgeLight, float shine,
                              float mergeRadius) {
        drawGlassBlur(new Matrix4f(), x1, y1, width1, height1, x2, y2, width2, height2, alpha, radii, cutSizes, tintColor, distortion, waveSize, edgeLight, shine, mergeRadius);
    }

    public void drawGlassBlur(Matrix4f matrix, float x, float y, float width, float height,
                              float alpha, float[] radii, float[] cutSizes, int tintColor,
                              float distortion, float waveSize, float edgeLight, float shine) {
        if (alpha <= 0.01f || width <= 0.5f || height <= 0.5f) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.getWindow() == null) return;

        if (!ScreenCaptureManager.hasCapture() || ScreenCaptureManager.getTexture() <= 0) {
            ScreenCaptureManager.captureScreen();
        }
        int textureId = ScreenCaptureManager.getTexture();
        if (textureId <= 0) return;

        ShaderProgram shader = MirageGlassShader.program;
        if (shader == null) return;

        if (matrix == null) matrix = new Matrix4f();

        float scaleX = matrix.m00();
        float scaleY = matrix.m11();
        float offX = matrix.m30();
        float offY = matrix.m31();

        float tx = x * scaleX + offX;
        float ty = y * scaleY + offY;
        float tw = width * scaleX;
        float th = height * scaleY;

        float[] r = radii != null && radii.length >= 4 ? radii : new float[]{radii != null && radii.length > 0 ? radii[0] : 0f, 0f, 0f, 0f, 0f};
        float[] c = cutSizes != null && cutSizes.length >= 4 ? cutSizes : NO_CUTS;

        float red = ((tintColor >> 16) & 0xFF) / 255.0f;
        float green = ((tintColor >> 8) & 0xFF) / 255.0f;
        float blue = (tintColor & 0xFF) / 255.0f;
        float tintAlpha = ((tintColor >> 24) & 0xFF) / 255.0f;

        int fbWidth = client.getFramebuffer() != null ? client.getFramebuffer().textureWidth : client.getWindow().getFramebufferWidth();
        int fbHeight = client.getFramebuffer() != null ? client.getFramebuffer().textureHeight : client.getWindow().getFramebufferHeight();
        float guiScale = (float) client.getWindow().getScaleFactor();
        float scaledW = (float) client.getWindow().getScaledWidth();
        float scaledH = (float) client.getWindow().getScaledHeight();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();

        RenderSystem.setShader(shader);

        if (shader.getUniform("u_rect") != null) shader.getUniform("u_rect").set(tx, ty, tw, th);
        if (shader.getUniform("u_screen") != null) shader.getUniform("u_screen").set(scaledW, scaledH, guiScale, alpha);
        if (shader.getUniform("u_resolution") != null) shader.getUniform("u_resolution").set((float) fbWidth, (float) fbHeight);
        if (shader.getUniform("u_radii") != null) shader.getUniform("u_radii").set(r[0] * scaleX, r[1] * scaleX, r[2] * scaleX, r[3] * scaleX);
        if (shader.getUniform("u_cuts") != null) shader.getUniform("u_cuts").set(c[0] * scaleX, c[1] * scaleX, c[2] * scaleX, c[3] * scaleX);
        if (shader.getUniform("u_tint") != null) shader.getUniform("u_tint").set(red, green, blue, tintAlpha);
        if (shader.getUniform("u_glass") != null) shader.getUniform("u_glass").set(distortion, waveSize, edgeLight, shine);
        if (shader.getUniform("u_blob0") != null) shader.getUniform("u_blob0").set(tx, ty, tw, th);
        if (shader.getUniform("u_blob1") != null) shader.getUniform("u_blob1").set(0f, 0f, 0f, 0f);
        if (shader.getUniform("u_blobs") != null) shader.getUniform("u_blobs").set(1.0f, 0f, 0f, 0f);

        RenderSystem.setShaderTexture(0, textureId);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION);
        buffer.vertex(matrix, x, y + height, 0);
        buffer.vertex(matrix, x + width, y + height, 0);
        buffer.vertex(matrix, x + width, y, 0);
        buffer.vertex(matrix, x, y, 0);
        BufferRenderer.drawWithGlobalProgram(buffer.end());

        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        GlStateManager._glBindFramebuffer(36008, 0);
        if (client.getFramebuffer() != null) {
            client.getFramebuffer().beginWrite(false);
        }
    }

    public void drawGlassBlur(Matrix4f matrix,
                              float x1, float y1, float width1, float height1,
                              float x2, float y2, float width2, float height2,
                              float alpha, float[] radii, float[] cutSizes, int tintColor,
                              float distortion, float waveSize, float edgeLight, float shine,
                              float mergeRadius) {
        if (alpha <= 0.01f || (width1 <= 0.5f && width2 <= 0.5f)) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.getWindow() == null) return;

        if (!ScreenCaptureManager.hasCapture() || ScreenCaptureManager.getTexture() <= 0) {
            ScreenCaptureManager.captureScreen();
        }
        int textureId = ScreenCaptureManager.getTexture();
        if (textureId <= 0) return;

        ShaderProgram shader = MirageGlassShader.program;
        if (shader == null) return;

        if (matrix == null) matrix = new Matrix4f();

        float scaleX = matrix.m00();
        float scaleY = matrix.m11();
        float offX = matrix.m30();
        float offY = matrix.m31();

        float tx1 = x1 * scaleX + offX;
        float ty1 = y1 * scaleY + offY;
        float tw1 = width1 * scaleX;
        float th1 = height1 * scaleY;

        float tx2 = x2 * scaleX + offX;
        float ty2 = y2 * scaleY + offY;
        float tw2 = width2 * scaleX;
        float th2 = height2 * scaleY;

        float padding = Math.max(0f, mergeRadius) + 8f;
        float drawX = Math.min(x1, x2) - padding;
        float drawY = Math.min(y1, y2) - padding;
        float drawRight = Math.max(x1 + width1, x2 + width2) + padding;
        float drawBottom = Math.max(y1 + height1, y2 + height2) + padding;
        float drawW = drawRight - drawX;
        float drawH = drawBottom - drawY;

        float[] r = radii != null && radii.length >= 4 ? radii : new float[]{radii != null && radii.length > 0 ? radii[0] : 0f, 0f, 0f, 0f};
        float[] c = cutSizes != null && cutSizes.length >= 4 ? cutSizes : NO_CUTS;

        float red = ((tintColor >> 16) & 0xFF) / 255.0f;
        float green = ((tintColor >> 8) & 0xFF) / 255.0f;
        float blue = (tintColor & 0xFF) / 255.0f;
        float tintAlpha = ((tintColor >> 24) & 0xFF) / 255.0f;

        int fbWidth = client.getFramebuffer() != null ? client.getFramebuffer().textureWidth : client.getWindow().getFramebufferWidth();
        int fbHeight = client.getFramebuffer() != null ? client.getFramebuffer().textureHeight : client.getWindow().getFramebufferHeight();
        float guiScale = (float) client.getWindow().getScaleFactor();
        float scaledW = (float) client.getWindow().getScaledWidth();
        float scaledH = (float) client.getWindow().getScaledHeight();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();

        RenderSystem.setShader(shader);

        if (shader.getUniform("u_rect") != null) shader.getUniform("u_rect").set(drawX * scaleX + offX, drawY * scaleY + offY, drawW * scaleX, drawH * scaleY);
        if (shader.getUniform("u_screen") != null) shader.getUniform("u_screen").set(scaledW, scaledH, guiScale, alpha);
        if (shader.getUniform("u_resolution") != null) shader.getUniform("u_resolution").set((float) fbWidth, (float) fbHeight);
        if (shader.getUniform("u_radii") != null) shader.getUniform("u_radii").set(r[0] * scaleX, r[1] * scaleX, r[2] * scaleX, r[3] * scaleX);
        if (shader.getUniform("u_cuts") != null) shader.getUniform("u_cuts").set(c[0] * scaleX, c[1] * scaleX, c[2] * scaleX, c[3] * scaleX);
        if (shader.getUniform("u_tint") != null) shader.getUniform("u_tint").set(red, green, blue, tintAlpha);
        if (shader.getUniform("u_glass") != null) shader.getUniform("u_glass").set(distortion, waveSize, edgeLight, shine);
        if (shader.getUniform("u_blob0") != null) shader.getUniform("u_blob0").set(tx1, ty1, tw1, th1);
        if (shader.getUniform("u_blob1") != null) shader.getUniform("u_blob1").set(tx2, ty2, tw2, th2);
        if (shader.getUniform("u_blobs") != null) shader.getUniform("u_blobs").set(2.0f, mergeRadius * scaleX, 0f, 0f);

        RenderSystem.setShaderTexture(0, textureId);

        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION);
        buffer.vertex(matrix, drawX, drawY + drawH, 0);
        buffer.vertex(matrix, drawX + drawW, drawY + drawH, 0);
        buffer.vertex(matrix, drawX + drawW, drawY, 0);
        buffer.vertex(matrix, drawX, drawY, 0);
        BufferRenderer.drawWithGlobalProgram(buffer.end());

        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        GlStateManager._glBindFramebuffer(36008, 0);
        if (client.getFramebuffer() != null) {
            client.getFramebuffer().beginWrite(false);
        }
    }
}
