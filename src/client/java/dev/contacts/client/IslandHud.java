package dev.contacts.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Telefon kapaliyken ekranin ust ortasinda kayarak inen bildirim bandi (1. gorsel). */
public class IslandHud {
    private static final int W = 200, H = 36, TOP = 6;
    private float t = 0f;
    private long last = System.nanoTime();

    public void render(GuiGraphicsExtractor g, DeltaTracker delta) {
        long now = System.nanoTime();
        float dt = (now - last) / 1_000_000_000f;
        last = now;

        PhoneState.Notice n = PhoneState.notice;
        if (n != null && !n.call() && System.currentTimeMillis() > n.until()) { PhoneState.notice = null; n = null; }
        if (n != null && n.call() && PhoneState.incoming == null) { PhoneState.notice = null; n = null; }
        if (n != null && PhoneState.dnd && !n.call()) n = null;
        if (Compat.screenOpen() && (n == null || !n.call())) n = null;

        float target = n != null ? 1f : 0f;
        t += (target - t) * Math.min(1f, dt * 10f);
        if (Math.abs(target - t) < 0.003f) t = target;
        if (t <= 0f) return;

        PhoneState.Notice shown = n != null ? n : PhoneState.notice;
        if (shown == null) return;

        int x = (g.guiWidth() - W) / 2;
        int y = Math.round(-H + (H + TOP) * t);

        Draw.round(g, x, y, W, H, 9, 0xE6141416);
        Compat.head(g, shown.who(), x + 7, y + 6, 24);
        Draw.text(g, shown.name(), x + 38, y + 7, 0xFFFFFFFF);
        Draw.text(g, Draw.fit(shown.text(), W - 48), x + 38, y + 20, 0xFFB8B8C0);
    }
}
