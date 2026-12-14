package dev.contacts.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.contacts.Contacts;
import dev.contacts.net.VideoFramePacket;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Oyun ici canli kamera onizleme, galeri (screenshots/), bilgisayardan ozel duvar kagidi ve FaceTime video akisi.
 */
public final class CameraFeed {
    public static final int PREVIEW_W = 64, PREVIEW_H = 96;
    public static final int WP_W = 150, WP_H = 300;
    public static final int NET_W = 36, NET_H = 54;

    public static final Identifier PREVIEW_ID = Contacts.id("camera_preview");
    public static final Identifier REMOTE_ID = Contacts.id("remote_video");
    public static final Identifier PHOTO_ID = Contacts.id("last_photo");
    public static final Identifier CUSTOM_WP_ID = Contacts.id("custom_wallpaper");

    private static DynamicTexture previewTex;
    private static DynamicTexture remoteTex;
    private static DynamicTexture photoTex;
    private static DynamicTexture customWpTex;

    private static final List<Identifier> GALLERY_IDS = new ArrayList<>();
    private static final List<DynamicTexture> GALLERY_TEXS = new ArrayList<>();
    private static final List<File> GALLERY_FILES = new ArrayList<>();

    private static boolean hasPreview, hasRemote, hasPhoto, hasCustomWp;
    private static long lastCaptureMs = 0;
    private static boolean captureInFlight = false;
    private static boolean armed = false;
    private static boolean armedStream = false;
    private static UUID armedPartner = null;
    private static volatile boolean pickerOpen = false;

    private CameraFeed() {}

    public static boolean hasPreview()  { return hasPreview; }
    public static boolean hasRemote()   { return hasRemote; }
    public static boolean hasPhoto()    { return hasPhoto; }
    public static boolean hasCustomWp() { return hasCustomWp; }
    public static void clearRemote()    { hasRemote = false; }

    public static int galleryCount()            { return GALLERY_IDS.size(); }
    public static Identifier galleryId(int idx) { return GALLERY_IDS.get(idx); }

    public static void loadSavedCustomWallpaper() {
        File f = PhoneState.customWallpaperFile();
        if (!f.isFile()) return;
        try (FileInputStream fis = new FileInputStream(f); NativeImage img = NativeImage.read(fis)) {
            NativeImage wp = cropAndScale(img, WP_W, WP_H);
            Minecraft.getInstance().execute(() -> applyCustomWallpaper(wp));
        } catch (Exception ignored) {}
    }

    /** Bilgisayardan yerel dosya secici (PNG/JPG) acip duvar kagidi olarak yukler. */
    public static void pickCustomWallpaperFromPC() {
        if (pickerOpen) return;
        pickerOpen = true;
        CompletableFuture.runAsync(() -> {
            try {
                String path = openNativeImageDialog();
                if (path != null && !path.isBlank()) {
                    File f = new File(path);
                    BufferedImage raw = ImageIO.read(f);
                    if (raw != null) {
                        NativeImage wp = bufferedToNativeScaled(raw, WP_W, WP_H);
                        try { wp.writeToFile(PhoneState.customWallpaperFile().toPath()); } catch (Exception ignored) {}
                        Minecraft mc = Minecraft.getInstance();
                        mc.execute(() -> {
                            applyCustomWallpaper(wp);
                            PhoneState.save();
                        });
                    }
                }
            } catch (Exception ex) {
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> mc.gui.hud.getChat().addClientSystemMessage(
                        net.minecraft.network.chat.Component.literal("Could not load wallpaper: " + ex.getMessage())));
            } finally {
                pickerOpen = false;
            }
        });
    }


    private static String openNativeImageDialog() throws Exception {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        ProcessBuilder pb;
        if (os.contains("win")) {
            String ps = "Add-Type -AssemblyName System.Windows.Forms; "
                    + "$f = New-Object System.Windows.Forms.Form; $f.TopMost = $true; $f.StartPosition = 'CenterScreen'; "
                    + "$d = New-Object System.Windows.Forms.OpenFileDialog; "
                    + "$d.Title = 'Choose Wallpaper'; "
                    + "$d.Filter = 'Images (*.png;*.jpg;*.jpeg)|*.png;*.jpg;*.jpeg'; "
                    + "if ($d.ShowDialog($f) -eq [System.Windows.Forms.DialogResult]::OK) { Write-Output $d.FileName }; "
                    + "$f.Dispose()";
            pb = new ProcessBuilder("powershell", "-NoProfile", "-STA", "-Command", ps);
        } else if (os.contains("mac")) {
            pb = new ProcessBuilder("osascript", "-e",
                    "POSIX path of (choose file of type {\"public.png\",\"public.jpeg\"} with prompt \"Choose Wallpaper\")");
        } else {
            pb = new ProcessBuilder("zenity", "--file-selection", "--title=Choose Wallpaper",
                    "--file-filter=Images | *.png *.jpg *.jpeg");
        }
        Process proc = pb.start();
        String result = null;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (!line.isBlank()) result = line.trim();
            }
        }
        proc.waitFor();
        return result;
    }

    private static void applyCustomWallpaper(NativeImage wp) {
        Minecraft mc = Minecraft.getInstance();
        if (customWpTex == null) {
            customWpTex = new DynamicTexture(() -> "custom_wallpaper", wp);
            mc.getTextureManager().register(CUSTOM_WP_ID, customWpTex);
        } else {
            customWpTex.setPixels(wp);
            customWpTex.upload();
        }
        hasCustomWp = true;
        PhoneState.wallpaper = 0;
    }

    private static NativeImage bufferedToNativeScaled(BufferedImage src, int dw, int dh) {
        int sw = src.getWidth(), sh = src.getHeight();
        double targetRatio = (double) dw / dh;
        double srcRatio = (double) sw / sh;
        int cw = sw, ch = sh, cx = 0, cy = 0;
        if (srcRatio > targetRatio) {
            cw = (int) (sh * targetRatio);
            cx = (sw - cw) / 2;
        } else {
            ch = (int) (sw / targetRatio);
            cy = (sh - ch) / 2;
        }
        BufferedImage scaled = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = scaled.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(src, 0, 0, dw, dh, cx, cy, cx + cw, cy + ch, null);
        g2.dispose();

        NativeImage out = new NativeImage(dw, dh, false);
        for (int y = 0; y < dh; y++) {
            for (int x = 0; x < dw; x++) {
                out.setPixel(x, y, scaled.getRGB(x, y));
            }
        }
        return out;
    }

    /** Bir sonraki karede HUD/PhoneScreen cizilmeden once dunya goruntusunu yakalamayi kurar. */
    public static void armCapture(boolean active, boolean streamToPartner, UUID partner) {
        armed = active;
        armedStream = streamToPartner;
        armedPartner = partner;
    }

    /** HUD ve PhoneScreen cizilmeden hemen once calisir; telefon icinde telefon olusmaz. */
    public static void onPreHudRender() {
        if (!armed || captureInFlight) return;
        long now = System.currentTimeMillis();
        if (now - lastCaptureMs < 125) return;
        lastCaptureMs = now;
        captureInFlight = true;
        final boolean stream = armedStream;
        final UUID partner = armedPartner;
        armed = false;

        Minecraft mc = Minecraft.getInstance();
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), full -> {
            try {
                NativeImage preview = cropAndScale(full, PREVIEW_W, PREVIEW_H);
                byte[] rgb565 = stream && partner != null ? encodeRgb565(preview, NET_W, NET_H) : null;
                mc.execute(() -> {
                    updatePreview(preview);
                    if (rgb565 != null) {
                        ClientPlayNetworking.send(new VideoFramePacket(partner, NET_W, NET_H, rgb565));
                    }
                });
            } finally {
                full.close();
                captureInFlight = false;
            }
        });
    }

    /** Cekilen son fotografi kucuk onizleme (thumbnail) olarak kaydeder. */
    public static void saveLastPhotoSnapshot() {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), full -> {
            try {
                NativeImage thumb = cropAndScale(full, PREVIEW_W, PREVIEW_H);
                mc.execute(() -> {
                    if (photoTex == null) {
                        photoTex = new DynamicTexture(() -> "last_photo", thumb);
                        mc.getTextureManager().register(PHOTO_ID, photoTex);
                    } else {
                        photoTex.setPixels(thumb);
                        photoTex.upload();
                    }
                    hasPhoto = true;
                });
            } finally {
                full.close();
            }
        });
    }

    /** screenshots/ klasorundeki en yeni 6 PNG fotografi galeriye yukler. */
    public static void refreshGallery() {
        Minecraft mc = Minecraft.getInstance();
        File dir = new File(mc.gameDirectory, "screenshots");
        File[] files = dir.isDirectory() ? dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".png")) : null;
        GALLERY_IDS.clear();
        GALLERY_FILES.clear();
        if (files == null || files.length == 0) return;

        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        int count = Math.min(6, files.length);
        for (int i = 0; i < count; i++) {
            File f = files[i];
            try (FileInputStream fis = new FileInputStream(f); NativeImage src = NativeImage.read(fis)) {
                NativeImage scaled = cropAndScale(src, WP_W, WP_H);
                Identifier id = Contacts.id("gallery_" + i);
                if (i < GALLERY_TEXS.size()) {
                    GALLERY_TEXS.get(i).setPixels(scaled);
                    GALLERY_TEXS.get(i).upload();
                } else {
                    DynamicTexture dt = new DynamicTexture(() -> "gallery_" + GALLERY_TEXS.size(), scaled);
                    mc.getTextureManager().register(id, dt);
                    GALLERY_TEXS.add(dt);
                }
                GALLERY_IDS.add(id);
                GALLERY_FILES.add(f);
            } catch (Exception ignored) {}
        }
    }

    /** Galerideki secilen fotografi telefon duvar kagidi yapar. */
    public static void setWallpaperFromGallery(int idx) {
        if (idx < 0 || idx >= GALLERY_FILES.size()) return;
        File f = GALLERY_FILES.get(idx);
        try (FileInputStream fis = new FileInputStream(f); NativeImage src = NativeImage.read(fis)) {
            NativeImage wp = cropAndScale(src, WP_W, WP_H);
            try { wp.writeToFile(PhoneState.customWallpaperFile().toPath()); } catch (Exception ignored) {}
            applyCustomWallpaper(wp);
            PhoneState.save();
        } catch (Exception ignored) {}
    }

    /** Karsi taraftan gelen FaceTime video karesini ekrana cizilebilir dokuya donusturur. */
    public static void onRemoteFrame(int w, int h, byte[] rgb565) {
        if (w <= 0 || h <= 0 || rgb565.length < w * h * 2) return;
        NativeImage img = new NativeImage(w, h, false);
        int idx = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int lo = rgb565[idx++] & 0xFF;
                int hi = rgb565[idx++] & 0xFF;
                int v = (hi << 8) | lo;
                int r = ((v >> 11) & 0x1F) * 255 / 31;
                int g = ((v >> 5) & 0x3F) * 255 / 63;
                int b = (v & 0x1F) * 255 / 31;
                img.setPixel(x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (remoteTex == null || remoteTex.getPixels() == null
                || remoteTex.getPixels().getWidth() != w || remoteTex.getPixels().getHeight() != h) {
            remoteTex = new DynamicTexture(() -> "contacts_remote", img);
            mc.getTextureManager().register(REMOTE_ID, remoteTex);
        } else {
            remoteTex.setPixels(img);
            remoteTex.upload();
        }
        hasRemote = true;
    }

    private static void updatePreview(NativeImage img) {
        Minecraft mc = Minecraft.getInstance();
        if (previewTex == null) {
            previewTex = new DynamicTexture(() -> "camera_preview", img);
            mc.getTextureManager().register(PREVIEW_ID, previewTex);
        } else {
            previewTex.setPixels(img);
            previewTex.upload();
        }
        hasPreview = true;
    }

    private static NativeImage cropAndScale(NativeImage src, int dw, int dh) {
        int sw = src.getWidth(), sh = src.getHeight();
        int cropH = sh;
        int cropW = Math.min(sw, (int) (cropH * ((double) dw / dh)));
        int sx0 = Math.max(0, (sw - cropW) / 2);
        NativeImage out = new NativeImage(dw, dh, false);
        for (int y = 0; y < dh; y++) {
            int sy = Math.min(sh - 1, (y * cropH) / dh);
            for (int x = 0; x < dw; x++) {
                int sx = Math.min(sw - 1, sx0 + (x * cropW) / dw);
                out.setPixel(x, y, src.getPixel(sx, sy));
            }
        }
        return out;
    }

    private static byte[] encodeRgb565(NativeImage src, int tw, int th) {
        byte[] data = new byte[tw * th * 2];
        int sw = src.getWidth(), sh = src.getHeight();
        int idx = 0;
        for (int y = 0; y < th; y++) {
            int sy = (y * sh) / th;
            for (int x = 0; x < tw; x++) {
                int sx = (x * sw) / tw;
                int argb = src.getPixel(sx, sy);
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                int rgb565 = ((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3);
                data[idx++] = (byte) (rgb565 & 0xFF);
                data[idx++] = (byte) ((rgb565 >> 8) & 0xFF);
            }
        }
        return data;
    }
}
