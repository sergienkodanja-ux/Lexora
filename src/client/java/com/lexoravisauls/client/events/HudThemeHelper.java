package com.lexoravisauls.client.events;

import com.lexoravisauls.client.core.ClientData;
import com.lexoravisauls.client.gui.LexoraGui;
import net.minecraft.client.gui.DrawContext;

public class HudThemeHelper {

    public static boolean isDark() {
        if (ClientData.moduleStates.containsKey("DarkTheme")) {
            return ClientData.moduleStates.get("DarkTheme");
        }
        if (LexoraGui.moduleStates != null && LexoraGui.moduleStates.containsKey("DarkTheme")) {
            return LexoraGui.moduleStates.get("DarkTheme");
        }
        return !ClientData.lightTheme;
    }

    public static int getTextColor(int alpha) {
        boolean dark = isDark();
        int rgb = dark ? 0xF1F1F6 : 0x0C0C10;
        return (alpha << 24) | rgb;
    }

    public static int getSecondaryTextColor(int alpha) {
        boolean dark = isDark();
        // В светлой теме - темный четкий цвет (0x22222E), чтобы метры, UUID и подписи были идеально видны
        int rgb = dark ? 0x8E8E9F : 0x22222E;
        return (alpha << 24) | rgb;
    }

    public static int getIconColor(int alpha) {
        boolean dark = isDark();
        int rgb = dark ? 0xFFFFFF : 0x0C0C10;
        return (alpha << 24) | rgb;
    }

    public static int getSeparatorColor(int alpha) {
        boolean dark = isDark();
        int rgb = dark ? 0x2A2A38 : 0x555566;
        return (alpha << 24) | rgb;
    }

    public static int getSlotBgColor(int alpha) {
        boolean dark = isDark();
        int rgb = dark ? 0x14141C : 0xE4E8F0;
        return ((Math.min(alpha, 230)) << 24) | rgb;
    }

    public static int getBarTrackColor(int alpha) {
        boolean dark = isDark();
        int rgb = dark ? 0x1E1E28 : 0xD5D9E2;
        return (alpha << 24) | rgb;
    }

    public static boolean isNeoGlass() {
        return isNeoGlass("HUD Style");
    }

    public static boolean isNeoGlass(String hudKey) {
        String style = ClientData.modeSettings.getOrDefault(hudKey,
                LexoraGui.modeSettings.getOrDefault(hudKey, "Classic"));
        return "Neo-Glass".equalsIgnoreCase(style);
    }

    public static void drawHudPanel(DrawContext context, float x, float y, float w, float h, float radius, int alpha, boolean blurEnabled) {
        drawHudPanel(context, x, y, w, h, radius, alpha, blurEnabled, false);
    }

    public static void drawHudPanel(DrawContext context, float x, float y, float w, float h, float radius, int alpha, boolean blurEnabled, boolean neo) {
        boolean dark = isDark();
        int bgColor;
        int borderCol;

        if (dark) {
            if (blurEnabled) {
                // Чистый темный фон под блюром БЕЗ белого свечения
                bgColor = (Math.min(alpha, 195) << 24) | 0x0A0A0E;
                borderCol = (Math.min(alpha, 40) << 24) | 0x1E1E28;
            } else {
                // 100% непрозрачный черный фон БЕЗ белых окантовок
                bgColor = (alpha << 24) | 0x0A0A0E;
                borderCol = (Math.min(alpha, 35) << 24) | 0x1E1E28;
            }
        } else {
            if (blurEnabled) {
                // Видный четкий белый цвет под блюром (молочное стекло)
                bgColor = (Math.min(alpha, 220) << 24) | 0xFFFFFF;
                borderCol = (Math.min(alpha, 40) << 24) | 0x000000;
            } else {
                // 100% непрозрачный чисто белый фон
                bgColor = (alpha << 24) | 0xFFFFFF;
                borderCol = (Math.min(alpha, 35) << 24) | 0x000000;
            }
        }

        if (blurEnabled && alpha > 10) {
            context.draw();
            try {
                com.lexoravisauls.client.gui.modern.ModernGuiRender.drawLiquidGlass(context, x, y, w, h, radius, 15f, bgColor);
            } catch (Throwable ignored) {
                RoundedRectShader.draw(context, x, y, w, h, radius, bgColor);
            }
            RoundedRectShader.draw(context, x - 0.7f, y - 0.7f, w + 1.4f, h + 1.4f, radius + 0.7f, borderCol);
        } else {
            RoundedRectShader.draw(context, x, y, w, h, radius, bgColor);
            RoundedRectShader.draw(context, x - 0.7f, y - 0.7f, w + 1.4f, h + 1.4f, radius + 0.7f, borderCol);
        }
    }

    public static void drawTwoBubblePanel(DrawContext context,
                                          float x1, float y1, float w1, float h1,
                                          float x2, float y2, float width2, float height2,
                                          float radius, int alpha, boolean blurEnabled, float mergeRadius) {
        if (alpha <= 5) return;
        boolean dark = isDark();

        int bgColor;
        int borderCol;

        // Строго без цвета темы: только светлая или темная как в 1 варианте!
        if (dark) {
            if (blurEnabled) {
                bgColor = (Math.min(alpha, 195) << 24) | 0x0A0A0E;
                borderCol = (Math.min(alpha, 40) << 24) | 0x1E1E28;
            } else {
                bgColor = (alpha << 24) | 0x0A0A0E;
                borderCol = (Math.min(alpha, 35) << 24) | 0x1E1E28;
            }
        } else {
            if (blurEnabled) {
                bgColor = (Math.min(alpha, 220) << 24) | 0xFFFFFF;
                borderCol = (Math.min(alpha, 40) << 24) | 0x000000;
            } else {
                bgColor = (alpha << 24) | 0xFFFFFF;
                borderCol = (Math.min(alpha, 35) << 24) | 0x000000;
            }
        }

        context.draw();
        if (blurEnabled && alpha > 10) {
            try {
                com.lexoravisauls.client.gui.modern.ModernGuiRender.drawLiquidGlass(context, x1, y1, w1, h1, radius, 15f, bgColor);
                com.lexoravisauls.client.gui.modern.ModernGuiRender.drawLiquidGlass(context, x2, y2, width2, height2, radius, 15f, bgColor);
            } catch (Throwable ignored) {
                RoundedRectShader.draw(context, x1, y1, w1, h1, radius, bgColor);
                RoundedRectShader.draw(context, x2, y2, width2, height2, radius, bgColor);
            }
        } else {
            RoundedRectShader.draw(context, x1, y1, w1, h1, radius, bgColor);
            RoundedRectShader.draw(context, x2, y2, width2, height2, radius, bgColor);
        }

        // Тонкая окантовка двух пузырей — в точности как в 1 варианте
        RoundedRectShader.draw(context, x1 - 0.7f, y1 - 0.7f, w1 + 1.4f, h1 + 1.4f, radius + 0.7f, borderCol);
        RoundedRectShader.draw(context, x2 - 0.7f, y2 - 0.7f, width2 + 1.4f, height2 + 1.4f, radius + 0.7f, borderCol);
    }
}
