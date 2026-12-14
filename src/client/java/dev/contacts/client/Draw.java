package dev.contacts.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

final class Draw {
    private Draw() {}

    /** Yuvarlatilmis dikdortgen (renkler ARGB, alfa dahil: 0xFF......). */
    static void round(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        for (int i = 0; i < h; i++) {
            int d = Math.min(i, h - 1 - i), inset = 0;
            if (d < r) {
                double dy = r - d - 0.5;
                inset = r - (int) Math.floor(Math.sqrt(Math.max(0, r * r - dy * dy)));
            }
            g.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
        }
    }


    /** Ekranin 4 kosesini telefon cercevesinin icine yuvarlatarak maskeler (kose tasmaz). */
    static void frameBezel(GuiGraphicsExtractor g, int x, int y, int w, int h, int bezel, int r, int outerCol, int innerCol) {
        int rOut = Math.min(r, Math.min(w, h) / 2);
        int rIn = Math.max(2, rOut - bezel);
        for (int i = 0; i < h; i++) {
            int dOut = Math.min(i, h - 1 - i), outInset = 0;
            if (dOut < rOut) {
                double dy = rOut - dOut - 0.5;
                outInset = rOut - (int) Math.floor(Math.sqrt(Math.max(0, rOut * rOut - dy * dy)));
            }
            if (i < bezel || i >= h - bezel) {
                int col = (i == 0 || i == h - 1) ? outerCol : innerCol;
                g.fill(x + outInset, y + i, x + w - outInset, y + i + 1, col);
            } else {
                int ii = i - bezel, ih = h - 2 * bezel;
                int dIn = Math.min(ii, ih - 1 - ii), inInset = 0;
                if (dIn < rIn) {
                    double dy = rIn - dIn - 0.5;
                    inInset = rIn - (int) Math.floor(Math.sqrt(Math.max(0, rIn * rIn - dy * dy)));
                }
                g.fill(x + outInset, y + i, x + outInset + 1, y + i + 1, outerCol);
                g.fill(x + outInset + 1, y + i, x + bezel + inInset, y + i + 1, innerCol);
                g.fill(x + w - bezel - inInset, y + i, x + w - outInset - 1, y + i + 1, innerCol);
                g.fill(x + w - outInset - 1, y + i, x + w - outInset, y + i + 1, outerCol);
            }
        }
    }

    static void tex(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h, int srcW, int srcH) {
        g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0.0f, 0.0f, w, h, srcW, srcH, srcW, srcH);
    }

    static void icon(GuiGraphicsExtractor g, Identifier id, int x, int y, int size) {
        tex(g, id, x, y, size, size, 64, 64);
    }

    static Font font() { return Minecraft.getInstance().font; }

    static void text(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.text(font(), s, x, y, color, false);
    }

    static void shadow(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.text(font(), s, x, y, color, true);
    }

    static void center(GuiGraphicsExtractor g, String s, int cx, int y, int color) {
        g.text(font(), s, cx - font().width(s) / 2, y, color, false);
    }

    static void centerShadow(GuiGraphicsExtractor g, String s, int cx, int y, int color) {
        g.text(font(), s, cx - font().width(s) / 2, y, color, true);
    }

    static void scaled(GuiGraphicsExtractor g, String s, int x, int y, float scale, int color, boolean shadow) {
        g.pose().pushMatrix();
        g.pose().translate((float) x, (float) y);
        g.pose().scale(scale, scale);
        g.text(font(), s, 0, 0, color, shadow);
        g.pose().popMatrix();
    }

    static void centerScaled(GuiGraphicsExtractor g, String s, int cx, int y, float scale, int color, boolean shadow) {
        g.pose().pushMatrix();
        g.pose().translate((float) cx, (float) y);
        g.pose().scale(scale, scale);
        g.text(font(), s, -font().width(s) / 2, 0, color, shadow);
        g.pose().popMatrix();
    }

    /** Arama ekrani ikonlari: 0=mute, 1=speaker, 2=camera, 3=flip, 4=message, 5=hangup. */
    static void drawCallIcon(GuiGraphicsExtractor g, int type, int cx, int cy, int col) {
        switch (type) {
            case 0 -> { // Mikrofon
                g.fill(cx - 2, cy - 5, cx + 2, cy + 1, col);
                g.fill(cx - 3, cy, cx - 2, cy + 2, col);
                g.fill(cx + 2, cy, cx + 3, cy + 2, col);
                g.fill(cx - 2, cy + 2, cx + 2, cy + 3, col);
                g.fill(cx, cy + 3, cx + 1, cy + 5, col);
                g.fill(cx - 2, cy + 5, cx + 3, cy + 6, col);
            }
            case 1 -> { // Hoparlor
                g.fill(cx - 5, cy - 2, cx - 2, cy + 2, col);
                g.fill(cx - 2, cy - 4, cx + 1, cy + 4, col);
                g.fill(cx + 2, cy - 2, cx + 3, cy + 2, col);
                g.fill(cx + 4, cy - 3, cx + 5, cy + 3, col);
            }
            case 2 -> { // Kamera
                g.fill(cx - 5, cy - 3, cx + 5, cy + 4, col);
                g.fill(cx - 2, cy - 5, cx + 2, cy - 3, col);
                g.fill(cx - 2, cy - 1, cx + 2, cy + 2, 0xFF22252D);
            }
            case 3 -> { // Kamera cevirme (flip)
                g.fill(cx - 4, cy - 4, cx + 3, cy - 2, col);
                g.fill(cx + 2, cy - 5, cx + 5, cy - 1, col);
                g.fill(cx - 3, cy + 2, cx + 4, cy + 4, col);
                g.fill(cx - 5, cy + 1, cx - 2, cy + 5, col);
            }
            case 4 -> { // Mesaj balonu
                g.fill(cx - 5, cy - 4, cx + 5, cy + 2, col);
                g.fill(cx - 3, cy + 2, cx - 1, cy + 4, col);
            }
            case 5 -> { // Telefon kapatma ahizesi
                g.fill(cx - 6, cy - 2, cx + 6, cy + 1, col);
                g.fill(cx - 7, cy, cx - 3, cy + 3, col);
                g.fill(cx + 3, cy, cx + 7, cy + 3, col);
            }
            default -> {}
        }
    }

    static String fit(String s, int maxW) {
        return font().width(s) <= maxW ? s : font().plainSubstrByWidth(s, Math.max(8, maxW - font().width(".."))) + "..";
    }
}
