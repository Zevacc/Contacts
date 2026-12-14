package dev.contacts.client;

import dev.contacts.Contacts;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * Oyuncu elinde Contacts telefonunu tutarken (PhoneScreen kapaliyken)
 * crosshair'i ve yurume/bakma kontrolunu kilitlemeden telefonu HUD'da canli gosterir.
 */
public class PhoneHud {
    private static final int PW = 136, PH = 264, BEZEL = 4;

    private static Identifier ico(String name) { return Contacts.id("textures/gui/icons/" + name + ".png"); }
    private static Identifier wp(int idx) {
        if (idx == 0 && CameraFeed.hasCustomWp()) return CameraFeed.CUSTOM_WP_ID;
        int safe = Math.max(1, Math.min(4, idx));
        return Contacts.id("textures/gui/wallpapers/wallpaper_" + safe + ".png");
    }

    public void render(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || Compat.screenOpen()) return;

        boolean holding = mc.player.getMainHandItem().is(Contacts.PHONE_ITEM)
                || mc.player.getOffhandItem().is(Contacts.PHONE_ITEM);
        if (!holding && PhoneState.callWith == null && PhoneState.incoming == null) return;

        float scale = Math.min(1.0f, Math.max(0.45f, (g.guiHeight() - 28f) / (float) PH));
        int x0 = 12;
        int y0 = Math.max(8, Math.round(g.guiHeight() - PH * scale - 14));

        g.pose().pushMatrix();
        g.pose().translate((float) x0, (float) y0);
        g.pose().scale(scale, scale);

        int sx = BEZEL, sy = BEZEL, sw = PW - 2 * BEZEL, sh = PH - 2 * BEZEL;

        // Telefon kasasi
        Draw.round(g, 0, 0, PW, PH, 14, 0xFF141416);
        Draw.round(g, 1, 1, PW - 2, PH - 2, 13, 0xFF000000);

        if (PhoneState.incoming != null) {
            renderIncoming(g, sx, sy, sw, sh);
        } else if (PhoneState.callWith != null) {
            renderInCall(g, sx, sy, sw, sh);
        } else {
            // Kilit / Duvar kagidi ekrani (yururken elde acik gorunum)
            Draw.tex(g, wp(PhoneState.wallpaper), sx, sy, sw, sh, 150, 300);
            String date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH));
            Draw.centerScaled(g, date, sx + sw / 2, sy + 16, 0.78f, 0xFFF2F2F7, true);
            String time = LocalTime.now().format(DateTimeFormatter.ofPattern("H:mm"));
            Draw.centerScaled(g, time, sx + sw / 2, sy + 28, 2.0f, 0xFFFFFFFF, true);

            if (PhoneState.lockNotice != null) {
                int cx = sx + 6, cy = sy + 60, cw = sw - 12, ch = 36;
                Draw.round(g, cx, cy, cw, ch, 8, 0xEFFFFFFF);
                Draw.icon(g, ico("messages"), cx + 5, cy + 8, 20);
                Draw.text(g, Draw.fit(PhoneState.lockNotice.name(), cw - 34), cx + 29, cy + 6, 0xFF111111);
                Draw.text(g, Draw.fit(PhoneState.lockNotice.text(), cw - 34), cx + 29, cy + 18, 0xFF3A3A3C);
            }
            Draw.centerScaled(g, "[Right Click / P] Open", sx + sw / 2, sy + sh - 18, 0.72f, 0xDDFFFFFF, true);
            Draw.round(g, sx + (sw - 48) / 2, sy + sh - 6, 48, 3, 1, 0xFFFFFFFF);
        }

        Draw.frameBezel(g, 0, 0, PW, PH, BEZEL, 14, 0xFF141416, 0xFF000000);
        g.pose().popMatrix();
    }

    private void renderIncoming(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        var e = PhoneState.incoming;
        if (e == null) return;
        Draw.round(g, sx, sy, sw, sh, 10, 0xFF151820);
        if (e.video() && CameraFeed.hasPreview()) {
            Draw.tex(g, CameraFeed.PREVIEW_ID, sx + 2, sy + 2, sw - 4, sh - 4, CameraFeed.PREVIEW_W, CameraFeed.PREVIEW_H);
        }
        Draw.scaled(g, LocalTime.now().format(DateTimeFormatter.ofPattern("H:mm")), sx + 8, sy + 5, 0.78f, 0xFFFFFFFF, false);
        Draw.centerShadow(g, e.otherName(), sx + sw / 2, sy + 22, 0xFFFFFFFF);
        Draw.centerScaled(g, e.video() ? "FaceTime Video" : "Voice Call", sx + sw / 2, sy + 34, 0.78f, 0xFFE5E5EA, true);
        if (!e.video() || !CameraFeed.hasPreview()) {
            Compat.head(g, e.otherPlayer(), sx + sw / 2 - 22, sy + 64, 44);
        }
        Draw.round(g, sx + 18, sy + sh - 52, 28, 28, 14, 0xFFFF3B30);
        Draw.drawCallIcon(g, 5, sx + 32, sy + sh - 38, 0xFFFFFFFF);
        Draw.centerScaled(g, "Decline", sx + 32, sy + sh - 20, 0.70f, 0xFFFFFFFF, true);

        Draw.round(g, sx + sw - 46, sy + sh - 52, 28, 28, 14, 0xFF34C759);
        Draw.center(g, "OK", sx + sw - 32, sy + sh - 42, 0xFFFFFFFF);
        Draw.centerScaled(g, "Accept", sx + sw - 32, sy + sh - 20, 0.70f, 0xFFFFFFFF, true);
        Draw.centerScaled(g, "[P] Answer", sx + sw / 2, sy + sh - 66, 0.72f, 0xCCFFFFFF, true);
    }

    private void renderInCall(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        Draw.round(g, sx, sy, sw, sh, 10, 0xFF151820);
        if (PhoneState.remoteCamOn && CameraFeed.hasRemote()) {
            Draw.tex(g, CameraFeed.REMOTE_ID, sx + 2, sy + 16, sw - 4, sh - 44, CameraFeed.NET_W, CameraFeed.NET_H);
        } else {
            Draw.round(g, sx + 4, sy + 16, sw - 8, sh - 44, 8, 0xFF1C1F26);
            Compat.head(g, PhoneState.callWith, sx + sw / 2 - 20, sy + 64, 40);
            Draw.centerScaled(g, PhoneState.callName + "'s camera is off", sx + sw / 2, sy + 110, 0.65f, 0xFFB0B4BC, false);
        }
        if (PhoneState.callVideo && CameraFeed.hasPreview()) {
            int pw = 28, ph = 42, px = sx + sw - pw - 6, py = sy + 18;
            Draw.tex(g, CameraFeed.PREVIEW_ID, px, py, pw, ph, CameraFeed.PREVIEW_W, CameraFeed.PREVIEW_H);
            g.outline(px, py, pw, ph, 0x99FFFFFF);
        }
        Draw.centerShadow(g, PhoneState.callName, sx + sw / 2, sy + 20, 0xFFFFFFFF);
        long start = PhoneState.callStart;
        String status = start == 0 ? "Calling..." : String.format("%02d:%02d", (System.currentTimeMillis() - start) / 60000, (System.currentTimeMillis() - start) / 1000 % 60);
        Draw.centerScaled(g, status, sx + sw / 2, sy + 32, 0.75f, 0xFFCCCCCC, true);
        Draw.centerScaled(g, "[P] Controls", sx + sw / 2, sy + sh - 18, 0.72f, 0xCCFFFFFF, true);
        Draw.round(g, sx + (sw - 48) / 2, sy + sh - 6, 48, 3, 1, 0xFFFFFFFF);
    }
}
