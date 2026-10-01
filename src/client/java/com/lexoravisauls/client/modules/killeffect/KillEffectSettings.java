package com.lexoravisauls.client.modules.killeffect;

import com.lexoravisauls.client.core.ClientData;
import com.lexoravisauls.client.gui.LexoraGui;

import java.awt.Color;

final class KillEffectSettings {

    private KillEffectSettings() {
    }

    static String mode(String key, String def) {
        return ClientData.modeSettings.getOrDefault(key, LexoraGui.modeSettings.getOrDefault(key, def));
    }

    static boolean bool(String key, boolean def) {
        return ClientData.moduleStates.getOrDefault(key, LexoraGui.moduleStates.getOrDefault(key, def));
    }

    static float slider(String key, float def) {
        return ClientData.numSettings.getOrDefault(key, LexoraGui.numSettings.getOrDefault(key, def));
    }

    static int color(String key, int defRgb) {
        float[] hsv = ClientData.colorSettings.get(key);
        if (hsv == null) {
            hsv = LexoraGui.colorSettings.get(key);
        }
        if (hsv != null) {
            return Color.HSBtoRGB(hsv[0], hsv[1], hsv[2]) & 0xFFFFFF;
        }
        return defRgb;
    }

    /** Whether the "Kill Effect" module itself is toggled on in the module list. */
    static boolean moduleEnabled() {
        return ClientData.moduleStates.getOrDefault("Kill Effect", LexoraGui.moduleStates.getOrDefault("Kill Effect", false));
    }
}
