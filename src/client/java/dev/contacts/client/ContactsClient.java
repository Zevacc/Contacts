package dev.contacts.client;

import dev.contacts.Contacts;
import dev.contacts.PhoneItem;
import dev.contacts.net.CallPackets.CallEvent;
import dev.contacts.net.CallPackets.CallMediaState;
import dev.contacts.net.ChatPacket;
import dev.contacts.net.VideoFramePacket;
import java.util.ArrayList;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

public class ContactsClient implements ClientModInitializer {
    public static final IslandHud ISLAND = new IslandHud();
    public static final PhoneHud PHONE_HUD = new PhoneHud();
    private static KeyMapping openKey;
    private static boolean wasPDown = false;

    @Override
    public void onInitializeClient() {
        PhoneState.load();
        CameraFeed.loadSavedCustomWallpaper();
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.contacts.open", InputConstants.KEY_P, KeyMapping.Category.register(Contacts.id("phone"))));

        PhoneItem.openClientPhone = () -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && !Compat.screenOpen()) Compat.openScreen(new PhoneScreen());
        };

        ClientPlayNetworking.registerGlobalReceiver(CallEvent.TYPE, (p, ctx) -> ctx.client().execute(() -> {
            switch (p.kind()) {
                case INVITE -> {
                    PhoneState.incoming = p;
                    PhoneState.notice = new PhoneState.Notice(p.otherPlayer(), p.otherName(),
                            (p.video() ? "FaceTime Video" : "Voice Call") + " - [P] Open", true, 0);
                    if (!PhoneState.dnd) Compat.playNotification();
                }
                case ACCEPT -> {
                    if (p.otherPlayer().equals(PhoneState.callWith)) {
                        PhoneState.callStart = System.currentTimeMillis();
                    }
                }
                case DECLINE -> {
                    if (PhoneState.incoming != null && PhoneState.incoming.otherPlayer().equals(p.otherPlayer())) {
                        PhoneState.recentCalls.add(0, new PhoneState.CallLog(p.otherPlayer(), p.otherName(), p.video(), true, System.currentTimeMillis()));
                        PhoneState.incoming = null;
                    }
                    if (p.otherPlayer().equals(PhoneState.callWith)) {
                        PhoneState.lastCallWith = p.otherPlayer();
                        PhoneState.lastCallName = p.otherName();
                        PhoneState.lastCallVideo = p.video();
                        PhoneState.callBusy = true;
                        PhoneState.clearCall();
                        CameraFeed.clearRemote();
                    }
                }
                case END -> {
                    if (PhoneState.incoming != null && PhoneState.incoming.otherPlayer().equals(p.otherPlayer())) {
                        PhoneState.recentCalls.add(0, new PhoneState.CallLog(p.otherPlayer(), p.otherName(), p.video(), true, System.currentTimeMillis()));
                        PhoneState.incoming = null;
                    }
                    if (p.otherPlayer().equals(PhoneState.callWith)) {
                        PhoneState.callBusy = false;
                        PhoneState.clearCall();
                        CameraFeed.clearRemote();
                    }
                }
            }
        }));

        ClientPlayNetworking.registerGlobalReceiver(CallMediaState.TYPE, (p, ctx) -> ctx.client().execute(() -> {
            if (p.other().equals(PhoneState.callWith)) {
                PhoneState.remoteCamOn = p.camOn();
                PhoneState.remoteMuted = p.muted();
                if (!p.camOn()) CameraFeed.clearRemote();
            }
        }));

        ClientPlayNetworking.registerGlobalReceiver(VideoFramePacket.TYPE, (p, ctx) -> ctx.client().execute(() -> {
            if (p.other().equals(PhoneState.callWith)) {
                PhoneState.remoteCamOn = true;
                CameraFeed.onRemoteFrame(p.width(), p.height(), p.rgb565());
            }
        }));

        ClientPlayNetworking.registerGlobalReceiver(ChatPacket.TYPE, (p, ctx) -> ctx.client().execute(() -> {
            PhoneState.chats.computeIfAbsent(p.other(), k -> new ArrayList<>()).add(new PhoneState.Msg(false, p.text()));
            PhoneState.Notice n = new PhoneState.Notice(p.other(), p.name(), p.text(), false, System.currentTimeMillis() + 4500);
            PhoneState.notice = n;
            PhoneState.lockNotice = n;
            if (!PhoneState.dnd) Compat.playNotification();
        }));

        LevelRenderEvents.END_MAIN.register(_ -> CameraFeed.onPreHudRender());
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, Contacts.id("island"), ISLAND::render);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, Contacts.id("phone_hud"), PHONE_HUD::render);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            boolean toggle = false;
            while (openKey.consumeClick()) toggle = true;
            boolean pDown = mc.player != null && InputConstants.isKeyDown(InputConstants.KEY_P);
            if (pDown && !wasPDown) toggle = true;
            wasPDown = pDown;

            if (toggle && mc.player != null) {
                if (!Compat.screenOpen()) {
                    Compat.openScreen(new PhoneScreen());
                } else if (mc.gui.screen() instanceof PhoneScreen ps && !ps.isTyping()) {
                    ps.onClose();
                }
            }
            if (!Compat.screenOpen() && PhoneState.callWith != null && PhoneState.callVideo) {
                CameraFeed.armCapture(true, true, PhoneState.callWith);
            }
            if (PhoneState.photoDelayTicks >= 0 && --PhoneState.photoDelayTicks < 0) {
                Compat.takePhoto();
                CameraFeed.saveLastPhotoSnapshot();
            }
        });
    }
}
