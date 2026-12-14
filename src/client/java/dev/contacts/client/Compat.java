package dev.contacts.client;

import dev.contacts.Contacts;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * Minecraft 26.3 API uyumluluk katmani.
 */
final class Compat {
    private static CameraType savedCameraType;
    private static SoundInstance currentDisc;

    private Compat() {}

    static void openScreen(Screen s) { Minecraft.getInstance().gui.setScreen(s); }
    static boolean screenOpen()      { return Minecraft.getInstance().gui.screen() != null; }

    static void head(GuiGraphicsExtractor g, UUID id, int x, int y, int size) {
        Minecraft mc = Minecraft.getInstance();
        PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(id);
        if (info != null) {
            PlayerFaceExtractor.extractRenderState(g, info.getSkin(), x, y, size);
        } else {
            g.fill(x, y, x + size, y + size, 0xFF555555);
        }
    }

    static void takePhoto() {
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(),
                msg -> mc.execute(() -> mc.gui.hud.getChat().addClientSystemMessage(msg)));
    }

    static void applyCameraMode(boolean active, boolean selfie) {
        Minecraft mc = Minecraft.getInstance();
        if (active) {
            if (savedCameraType == null) savedCameraType = mc.options.getCameraType();
            CameraType target = selfie ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON;
            if (mc.options.getCameraType() != target) mc.options.setCameraType(target);
        } else if (savedCameraType != null) {
            mc.options.setCameraType(savedCameraType);
            savedCameraType = null;
        }
    }

    static void playNotification() {
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(Contacts.NOTIFICATION_SOUND, 1.0f));
    }

    static void playDisc(SoundEvent sound) {
        stopMusic();
        if (sound != null) {
            currentDisc = SimpleSoundInstance.forUI(sound, 1.0f);
            Minecraft.getInstance().getSoundManager().play(currentDisc);
        }
    }

    static void stopMusic() {
        var sm = Minecraft.getInstance().getSoundManager();
        if (currentDisc != null) {
            sm.stop(currentDisc);
            currentDisc = null;
        }
        sm.stop(null, SoundSource.RECORDS);
    }
}
