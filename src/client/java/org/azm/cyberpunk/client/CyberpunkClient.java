package org.azm.cyberpunk.client;

import com.lexoravisauls.client.gui.modern.LiquidGlassPipeline;

public class CyberpunkClient {
    public static final CyberpunkClient get = new CyberpunkClient();
    public final Render2D render2D = new Render2D();

    public static class Render2D {
        public LiquidGlassPipeline getGlassPipeline() {
            return LiquidGlassPipeline.getInstance();
        }
    }
}
