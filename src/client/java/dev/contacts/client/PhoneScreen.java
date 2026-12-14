package dev.contacts.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.contacts.Contacts;
import dev.contacts.net.CallPackets.CallAction;
import dev.contacts.net.CallPackets.CallMediaState;
import dev.contacts.net.CallPackets.Kind;
import dev.contacts.net.ChatPacket;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

public class PhoneScreen extends Screen {
    enum Page {
        LOCK, SETUP, HOME, MESSAGES, CHAT, FACETIME, PHONE, CONTACTS, CAMERA, LIBRARY, CLOCK, SETTINGS,
        APP_STORE, NOTES, COORDS, CALCULATOR, MUSIC, WEATHER, GAME,
        INCOMING, INCALL
    }

    record AppInfo(String id, String label, Identifier icon, Page page, boolean storeApp) {}
    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private static final int PW = 168, PH = 336, BEZEL = 5;

    private static Identifier ico(String name) { return Contacts.id("textures/gui/icons/" + name + ".png"); }
    private static Identifier wp(int idx) {
        if (idx == 0 && CameraFeed.hasCustomWp()) return CameraFeed.CUSTOM_WP_ID;
        int safe = Math.max(1, Math.min(4, idx));
        return Contacts.id("textures/gui/wallpapers/wallpaper_" + safe + ".png");
    }

    private static final List<AppInfo> BUILTIN_APPS = List.of(
        new AppInfo("phone", "Phone", ico("phone"), Page.PHONE, false),
        new AppInfo("contacts", "Contacts", ico("contacts"), Page.CONTACTS, false),
        new AppInfo("facetime", "FaceTime", ico("facetime"), Page.FACETIME, false),
        new AppInfo("clock", "Clock", ico("clock"), Page.CLOCK, false),
        new AppInfo("camera", "Camera", ico("camera"), Page.CAMERA, false),
        new AppInfo("library", "Library", ico("library"), Page.LIBRARY, false)
    );

    private static final List<AppInfo> STORE_APPS = List.of(
        new AppInfo("notes", "Notes", ico("notes"), Page.NOTES, true),
        new AppInfo("coords", "Coords", ico("coords"), Page.COORDS, true),
        new AppInfo("calculator", "Calc", ico("calculator"), Page.CALCULATOR, true),
        new AppInfo("music", "Music", ico("music"), Page.MUSIC, true),
        new AppInfo("weather", "Weather", ico("weather"), Page.WEATHER, true),
        new AppInfo("game", "RailRun", ico("game"), Page.GAME, true)
    );

    private static final String[] MODES = {"PHOTO", "SELFIE", "PORTRAIT"};

    private Page page;
    private UUID chatWith;
    private String chatName = "";
    private final StringBuilder input = new StringBuilder();
    private final List<Hit> hits = new ArrayList<>();
    private boolean muted, speaker, camOn;
    private int x0, y0;
    private float uiScale = 1.0f, ox = 0f, oy = 0f;
    private double dragStartY = -1, dragCurY = -1;
    private int selectedPhoto = -1;

    // Calculator state
    private String calcDisplay = "0";
    private double calcAcc = 0;
    private char calcOp = 0;
    private boolean calcClearNext = false;

    // Music state
    private String playingDisc = "";

    // Mini-game (RailRunner) state
    private int gameLane = 1, gameScore = 0, gameBest = 0, obsLane = 0, obsY = 24, obs2Lane = -1, obs2Y = 24;
    private boolean gameOver = false;
    private long lastGameTick = 0;

    public PhoneScreen() {
        super(Component.literal("Contacts"));
        if (PhoneState.incoming != null) page = Page.INCOMING;
        else if (PhoneState.callWith != null) {
            page = Page.INCALL;
            camOn = PhoneState.callVideo;
        } else {
            page = (PhoneState.lockEnabled && PhoneState.locked)
                    ? Page.LOCK
                    : (PhoneState.setupDone ? Page.HOME : Page.SETUP);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    public boolean isTyping() { return page == Page.CHAT || page == Page.NOTES; }

    @Override
    public void removed() {
        releaseMoveKeys();
        Minecraft.getInstance().onTextInputFocusChange(this, false);
        Compat.applyCameraMode(false, false);
        super.removed();
    }

    private void setMoveKey(KeyEvent e, boolean down) {
        var opt = Minecraft.getInstance().options;
        if (opt.keyUp.matches(e)) opt.keyUp.setDown(down);
        if (opt.keyDown.matches(e)) opt.keyDown.setDown(down);
        if (opt.keyLeft.matches(e)) opt.keyLeft.setDown(down);
        if (opt.keyRight.matches(e)) opt.keyRight.setDown(down);
        if (opt.keyJump.matches(e)) opt.keyJump.setDown(down);
        if (opt.keySprint.matches(e)) opt.keySprint.setDown(down);
        if (opt.keyShift.matches(e)) opt.keyShift.setDown(down);
    }

    private void releaseMoveKeys() {
        var opt = Minecraft.getInstance().options;
        opt.keyUp.setDown(false);
        opt.keyDown.setDown(false);
        opt.keyLeft.setDown(false);
        opt.keyRight.setDown(false);
        opt.keyJump.setDown(false);
        opt.keySprint.setDown(false);
        opt.keyShift.setDown(false);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        hits.clear();
        uiScale = Math.min(1.0f, Math.max(0.45f, (this.height - 16f) / (float) PH));
        ox = (this.width - PW * uiScale) / 2.0f;
        oy = (this.height - PH * uiScale) / 2.0f;
        x0 = 0;
        y0 = 0;

        g.pose().pushMatrix();
        g.pose().translate(ox, oy);
        g.pose().scale(uiScale, uiScale);

        if (PhoneState.incoming != null && page != Page.INCOMING && page != Page.INCALL) page = Page.INCOMING;
        if (PhoneState.incoming == null && page == Page.INCOMING) {
            page = (PhoneState.lockEnabled && PhoneState.locked) ? Page.LOCK : Page.HOME;
        }
        if (PhoneState.callWith == null && !PhoneState.callBusy && page == Page.INCALL) page = Page.HOME;

        boolean camActive = (page == Page.CAMERA) || (page == Page.INCALL && camOn);
        boolean selfie = (page == Page.CAMERA && PhoneState.cameraMode == 1) || PhoneState.selfieCamera;
        Compat.applyCameraMode(camActive, selfie);
        CameraFeed.armCapture(camActive, page == Page.INCALL && camOn, PhoneState.callWith);

        // Dis kasa + ince cerceve
        Draw.round(g, x0, y0, PW, PH, 16, 0xFF141416);
        Draw.round(g, x0 + 1, y0 + 1, PW - 2, PH - 2, 15, 0xFF000000);
        int sx = x0 + BEZEL, sy = y0 + BEZEL, sw = PW - 2 * BEZEL, sh = PH - 2 * BEZEL;

        boolean hasWallpaper = (page == Page.LOCK || page == Page.HOME);
        boolean dark = hasWallpaper || page == Page.CAMERA || page == Page.INCALL || page == Page.INCOMING || page == Page.GAME;
        if (hasWallpaper) {
            Draw.tex(g, wp(PhoneState.wallpaper), sx, sy, sw, sh, 150, 300);
            if (page == Page.HOME) Draw.round(g, sx, sy, sw, sh, 11, 0x1A000000);
        } else {
            int bg = switch (page) {
                case CAMERA, GAME -> 0xFF0A0A0C;
                case INCALL, INCOMING -> 0xFF151820;
                default -> 0xFFF7F7FA;
            };
            Draw.round(g, sx, sy, sw, sh, 11, bg);
        }

        // Durum cubugu: saat + Dynamic Island + sinyal/batarya
        boolean typing = (page == Page.CHAT || page == Page.NOTES);
        Minecraft.getInstance().onTextInputFocusChange(this, typing);
        if (typing) releaseMoveKeys();
        int ink = dark ? 0xFFFFFFFF : 0xFF111111;
        if (page != Page.LOCK) Draw.text(g, LocalTime.now().format(DateTimeFormatter.ofPattern("H:mm")), sx + 12, sy + 6, ink);
        drawStatusIcons(g, sx + sw - 34, sy + 7, ink);

        switch (page) {
            case LOCK -> lockScreen(g, sx, sy, sw, sh);
            case SETUP -> setupScreen(g, sx, sy, sw, sh);
            case HOME -> home(g, sx, sy, sw, sh);
            case MESSAGES -> contactList(g, sx, sy, sw, "Messages", false);
            case CHAT -> chat(g, sx, sy, sw, sh);
            case FACETIME -> faceTimeList(g, sx, sy, sw);
            case PHONE -> contactList(g, sx, sy, sw, "Phone", true);
            case CONTACTS -> contactList(g, sx, sy, sw, "Contacts", false);
            case CAMERA -> camera(g, sx, sy, sw, sh);
            case LIBRARY -> library(g, sx, sy, sw, sh);
            case CLOCK -> clock(g, sx, sy, sw, sh);
            case SETTINGS -> settings(g, sx, sy, sw);
            case APP_STORE -> appStore(g, sx, sy, sw);
            case NOTES -> notesApp(g, sx, sy, sw, sh);
            case COORDS -> coordsApp(g, sx, sy, sw);
            case CALCULATOR -> calculatorApp(g, sx, sy, sw, sh);
            case MUSIC -> musicApp(g, sx, sy, sw);
            case WEATHER -> weatherApp(g, sx, sy, sw);
            case GAME -> gameApp(g, sx, sy, sw, sh);
            case INCOMING -> incoming(g, sx, sy, sw, sh);
            case INCALL -> inCall(g, sx, sy, sw, sh);
        }

        // Home cubugu
        if (page != Page.LOCK && page != Page.SETUP) {
            int bw = 54, bx = sx + (sw - bw) / 2, by = sy + sh - 7;
            Draw.round(g, bx, by, bw, 3, 1, dark ? 0xDDFFFFFF : 0xAA000000);
            if (page != Page.HOME && page != Page.INCALL && page != Page.INCOMING) {
                hits.add(new Hit(bx - 12, by - 8, bw + 24, 16, () -> {
                    input.setLength(0);
                    selectedPhoto = -1;
                    page = Page.HOME;
                }));
            }
        }
        Draw.frameBezel(g, x0, y0, PW, PH, BEZEL, 16, 0xFF141416, 0xFF000000);
        g.pose().popMatrix();
    }

    private void drawStatusIcons(GuiGraphicsExtractor g, int x, int y, int col) {
        // Sinyal cubuklari
        g.fill(x, y + 4, x + 2, y + 6, col);
        g.fill(x + 3, y + 2, x + 5, y + 6, col);
        g.fill(x + 6, y, x + 8, y + 6, col);
        // Batarya
        g.outline(x + 11, y, 11, 6, col);
        g.fill(x + 12, y + 1, x + 20, y + 5, col);
        g.fill(x + 22, y + 2, x + 23, y + 4, col);
    }

    private void btn(GuiGraphicsExtractor g, int x, int y, int w, int h, int color, String label, int tc, Runnable r) {
        Draw.round(g, x, y, w, h, Math.min(h / 2, 7), color);
        if (label != null) Draw.center(g, label, x + w / 2, y + (h - 8) / 2, tc);
        hits.add(new Hit(x, y, w, h, r));
    }

    private void openLibrary() {
        selectedPhoto = -1;
        CameraFeed.refreshGallery();
        page = Page.LIBRARY;
    }

    // ------------------------------------------------------------ Lock Screen (referans gorsel stili)
    private void lockScreen(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        int slide = (dragStartY >= 0 && dragCurY >= 0) ? Math.max(0, Math.min(60, (int) (dragStartY - dragCurY))) : 0;
        int oy = sy - slide;

        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH));
        Draw.centerScaled(g, date, sx + sw / 2, oy + 20, 0.85f, 0xFFF2F2F7, true);

        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("H:mm"));
        Draw.centerScaled(g, time, sx + sw / 2, oy + 32, 2.5f, 0xFFFFFFFF, true);

        PhoneState.Notice ln = PhoneState.lockNotice;
        if (ln != null) {
            int cx = sx + 8, cy = oy + 66, cw = sw - 16, ch = 42;
            Draw.round(g, cx, cy, cw, ch, 9, 0xEFFFFFFF);
            Draw.icon(g, ico("messages"), cx + 6, cy + 10, 22);
            Draw.text(g, Draw.fit(ln.name(), cw - 58), cx + 33, cy + 7, 0xFF111111);
            Draw.scaled(g, "now", cx + cw - 20, cy + 8, 0.75f, 0xFF8E8E93, false);
            Draw.text(g, Draw.fit(ln.text(), cw - 40), cx + 33, cy + 21, 0xFF3A3A3C);
            hits.add(new Hit(cx, cy, cw, ch, () -> {
                PhoneState.locked = false;
                if (PhoneState.setupDone) openChat(ln.who(), ln.name());
                else page = Page.SETUP;
            }));
        }

        Draw.centerScaled(g, "Swipe up to unlock", sx + sw / 2, sy + sh - 20 - slide / 2, 0.80f, 0xDDFFFFFF, true);
        Draw.round(g, sx + (sw - 54) / 2, sy + sh - 7 - slide / 2, 54, 3, 1, 0xFFFFFFFF);
        hits.add(new Hit(sx, sy + sh - 36, sw, 36, () -> {
            PhoneState.locked = false;
            page = PhoneState.setupDone ? Page.HOME : Page.SETUP;
        }));
    }

    // ------------------------------------------------------------ Kurulum Ekrani
    private void setupScreen(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        Draw.round(g, sx + 8, sy + 20, sw - 16, 36, 9, 0xFFFFFFFF);
        Draw.center(g, "ContactsOS Setup", sx + sw / 2, sy + 26, 0xFF111111);
        Draw.center(g, "Choose wallpaper & settings", sx + sw / 2, sy + 39, 0xFF8E8E93);

        Draw.text(g, "Wallpaper", sx + 10, sy + 64, 0xFF111111);
        for (int i = 1; i <= 4; i++) {
            final int wIdx = i;
            int wx = sx + 10 + (i - 1) * 32;
            Draw.tex(g, wp(i), wx, sy + 78, 28, 50, 150, 300);
            if (PhoneState.wallpaper == i) g.outline(wx - 1, sy + 77, 30, 52, 0xFF0A84FF);
            hits.add(new Hit(wx, sy + 78, 28, 50, () -> { PhoneState.wallpaper = wIdx; PhoneState.save(); }));
        }

        btn(g, sx + 10, sy + 134, (sw - 24) / 2, 18, 0xFFE5F1FF, "From PC", 0xFF0A84FF, CameraFeed::pickCustomWallpaperFromPC);
        btn(g, sx + 14 + (sw - 24) / 2, sy + 134, (sw - 24) / 2, 18, 0xFFE5E5EA, "Gallery", 0xFF111111, this::openLibrary);

        Draw.round(g, sx + 10, sy + 160, sw - 20, 54, 9, 0xFFFFFFFF);
        Draw.text(g, "Lock Screen", sx + 16, sy + 169, 0xFF111111);
        btn(g, sx + sw - 52, sy + 165, 36, 16, PhoneState.lockEnabled ? 0xFF34C759 : 0xFFD1D1D6,
                PhoneState.lockEnabled ? "ON" : "OFF", 0xFFFFFFFF, () -> { PhoneState.lockEnabled = !PhoneState.lockEnabled; PhoneState.save(); });

        Draw.text(g, "Do Not Disturb", sx + 16, sy + 193, 0xFF111111);
        btn(g, sx + sw - 52, sy + 189, 36, 16, PhoneState.dnd ? 0xFF34C759 : 0xFFD1D1D6,
                PhoneState.dnd ? "ON" : "OFF", 0xFFFFFFFF, () -> { PhoneState.dnd = !PhoneState.dnd; PhoneState.save(); });

        btn(g, sx + 14, sy + sh - 44, sw - 28, 26, 0xFF0A84FF, "Get Started", 0xFFFFFFFF, () -> {
            PhoneState.setupDone = true;
            PhoneState.save();
            page = Page.HOME;
        });
    }

    // ------------------------------------------------------------ Home Screen (referans gorsel stili)
    private void home(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        List<AppInfo> gridApps = new ArrayList<>(BUILTIN_APPS);
        for (AppInfo sa : STORE_APPS) {
            if (PhoneState.installedApps.contains(sa.id())) gridApps.add(sa);
        }

        int cell = 26, gap = 10, gy = sy + 26;
        int startX = sx + (sw - (4 * cell + 3 * gap)) / 2;
        for (int i = 0; i < gridApps.size() && i < 12; i++) {
            AppInfo a = gridApps.get(i);
            int ax = startX + (i % 4) * (cell + gap);
            int ay = gy + (i / 4) * (cell + 16);
            Draw.icon(g, a.icon(), ax, ay, cell);
            hits.add(new Hit(ax, ay, cell, cell, () -> {
                input.setLength(0);
                if (a.page() == Page.LIBRARY) openLibrary();
                else page = a.page();
            }));
            Draw.centerScaled(g, a.label(), ax + cell / 2, ay + cell + 2, 0.70f, 0xFFFFFFFF, true);
        }

        // Search hapi (dock ustu)
        int sbx = sx + (sw - 46) / 2, sby = sy + sh - 66;
        Draw.round(g, sbx, sby, 46, 13, 6, 0x66000000);
        Draw.centerShadow(g, "Search", sx + sw / 2, sby + 3, 0xFFE5E5EA);
        hits.add(new Hit(sbx, sby, 46, 13, () -> page = Page.APP_STORE));

        // Buzlu alt dock
        int dy = sy + sh - 48;
        Draw.round(g, sx + 6, dy, sw - 12, 34, 12, 0x66FFFFFF);
        List<AppInfo> dock = List.of(
            new AppInfo("store", "Store", ico("app_store"), Page.APP_STORE, false),
            new AppInfo("settings", "Settings", ico("settings"), Page.SETTINGS, false),
            new AppInfo("messages", "Msg", ico("messages"), Page.MESSAGES, false),
            PhoneState.installedApps.contains("game")
                ? new AppInfo("game", "Game", ico("game"), Page.GAME, true)
                : new AppInfo("camera", "Cam", ico("camera"), Page.CAMERA, false)
        );
        int dg = (sw - 12 - 4 * 26) / 5;
        for (int i = 0; i < dock.size(); i++) {
            AppInfo d = dock.get(i);
            int dx = sx + 6 + dg + i * (26 + dg);
            Draw.icon(g, d.icon(), dx, dy + 4, 26);
            hits.add(new Hit(dx, dy + 4, 26, 26, () -> { input.setLength(0); page = d.page(); }));
        }
    }

    private List<PlayerInfo> others() {
        var conn = Minecraft.getInstance().getConnection();
        if (conn == null || Minecraft.getInstance().player == null) return List.of();
        UUID me = Minecraft.getInstance().player.getUUID();
        return conn.getOnlinePlayers().stream().filter(p -> !p.getProfile().id().equals(me)).toList();
    }

    private void contactList(GuiGraphicsExtractor g, int sx, int sy, int sw, String title, boolean calls) {
        Draw.text(g, title, sx + 10, sy + 20, 0xFF111111);
        int y = sy + 38;
        List<PlayerInfo> list = others();
        if (list.isEmpty()) Draw.text(g, "No players online", sx + 10, y, 0xFF8E8E93);
        for (PlayerInfo p : list) {
            if (y > sy + PH - 44) break;
            UUID id = p.getProfile().id();
            String name = p.getProfile().name();
            Draw.round(g, sx + 6, y - 2, sw - 12, 24, 7, 0xFFFFFFFF);
            Compat.head(g, id, sx + 9, y, 20);
            Draw.text(g, Draw.fit(name, calls ? 54 : 88), sx + 34, y + 6, 0xFF111111);
            if (calls) {
                btn(g, sx + sw - 54, y + 2, 20, 16, 0xFFE5E5EA, "A", 0xFF111111, () -> startCall(id, name, false));
                btn(g, sx + sw - 30, y + 2, 20, 16, 0xFF34C759, "V", 0xFFFFFFFF, () -> startCall(id, name, true));
            } else {
                hits.add(new Hit(sx + 6, y - 2, sw - 12, 24, () -> openChat(id, name)));
            }
            y += 28;
        }
    }

    private void faceTimeList(GuiGraphicsExtractor g, int sx, int sy, int sw) {
        Draw.text(g, "FaceTime", sx + 10, sy + 20, 0xFF111111);
        Draw.text(g, "RECENT", sx + 10, sy + 36, 0xFF8E8E93);
        int y = sy + 48;
        for (int i = 0; i < Math.min(3, PhoneState.recentCalls.size()); i++) {
            var c = PhoneState.recentCalls.get(i);
            Draw.round(g, sx + 6, y - 1, sw - 12, 22, 6, 0xFFFFFFFF);
            Compat.head(g, c.who(), sx + 9, y + 1, 18);
            Draw.text(g, Draw.fit(c.name(), 64), sx + 31, y + 1, c.missed() ? 0xFFFF3B30 : 0xFF111111);
            Draw.text(g, c.missed() ? "Missed" : (c.video() ? "FaceTime" : "Audio"), sx + 31, y + 11, 0xFF8E8E93);
            btn(g, sx + sw - 28, y + 2, 18, 16, 0xFF34C759, "V", 0xFFFFFFFF, () -> startCall(c.who(), c.name(), true));
            y += 25;
        }
        Draw.text(g, "CONTACTS", sx + 10, y + 4, 0xFF8E8E93);
        y += 16;
        List<PlayerInfo> list = others();
        if (list.isEmpty()) Draw.text(g, "No players online", sx + 10, y, 0xFF8E8E93);
        for (PlayerInfo p : list) {
            if (y > sy + PH - 44) break;
            UUID id = p.getProfile().id();
            String name = p.getProfile().name();
            Draw.round(g, sx + 6, y - 1, sw - 12, 22, 6, 0xFFFFFFFF);
            Compat.head(g, id, sx + 9, y + 1, 18);
            Draw.text(g, Draw.fit(name, 54), sx + 31, y + 6, 0xFF111111);
            btn(g, sx + sw - 50, y + 2, 18, 16, 0xFFE5E5EA, "A", 0xFF111111, () -> startCall(id, name, false));
            btn(g, sx + sw - 28, y + 2, 18, 16, 0xFF34C759, "V", 0xFFFFFFFF, () -> startCall(id, name, true));
            y += 25;
        }
    }

    private void chat(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        Draw.round(g, sx, sy, sw, 48, 0, 0xFFFFFFFF);
        Compat.head(g, chatWith, sx + sw / 2 - 10, sy + 15, 20);
        Draw.center(g, Draw.fit(chatName, 60), sx + sw / 2, sy + 37, 0xFF111111);
        btn(g, sx + 6, sy + 17, 20, 14, 0xFFE5E5EA, "<", 0xFF111111, () -> page = Page.MESSAGES);
        btn(g, sx + sw - 46, sy + 17, 18, 14, 0xFF0A84FF, "V", 0xFFFFFFFF, () -> startCall(chatWith, chatName, true));
        btn(g, sx + sw - 24, sy + 17, 18, 14, 0xFF34C759, "A", 0xFFFFFFFF, () -> startCall(chatWith, chatName, false));

        List<PhoneState.Msg> msgs = PhoneState.chats.getOrDefault(chatWith, List.of());
        int y = sy + sh - 52;
        for (int i = msgs.size() - 1; i >= 0 && y > sy + 52; i--) {
            PhoneState.Msg m = msgs.get(i);
            String t = Draw.fit(m.text(), 96);
            int w = Draw.font().width(t) + 10;
            int bx = m.mine() ? sx + sw - w - 8 : sx + 8;
            Draw.round(g, bx, y, w, 14, 7, m.mine() ? 0xFF0A84FF : 0xFFE5E5EA);
            Draw.text(g, t, bx + 5, y + 3, m.mine() ? 0xFFFFFFFF : 0xFF111111);
            y -= 18;
        }
        Draw.round(g, sx + 6, sy + sh - 34, sw - 12, 18, 9, 0xFFE5E5EA);
        boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
        String shown = input.length() == 0 ? "Text Message" : Draw.fit(input + (blink ? "|" : ""), sw - 44);
        Draw.text(g, shown, sx + 12, sy + sh - 29, input.length() == 0 ? 0xFF8E8E93 : 0xFF111111);
        btn(g, sx + sw - 30, sy + sh - 32, 20, 14, 0xFF0A84FF, "^", 0xFFFFFFFF, this::sendMessage);
    }

    private void camera(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        int vx = sx + 4, vy = sy + 20, vw = sw - 8, vh = sh - 90;
        if (CameraFeed.hasPreview()) {
            Draw.tex(g, CameraFeed.PREVIEW_ID, vx, vy, vw, vh, CameraFeed.PREVIEW_W, CameraFeed.PREVIEW_H);
        } else {
            Draw.round(g, vx, vy, vw, vh, 6, 0xFF1C1C1E);
            Draw.center(g, "Starting camera...", sx + sw / 2, vy + vh / 2, 0xFF888888);
        }

        Draw.text(g, PhoneState.selfieCamera ? "FRONT" : "BACK", sx + 10, sy + 25, 0xFFFFD60A);
        if (System.currentTimeMillis() < PhoneState.photoFlashUntil) {
            g.fill(vx, vy, vx + vw, vy + vh, 0xAAFFFFFF);
        }

        int my = sy + sh - 64, mw = sw / 3;
        for (int i = 0; i < MODES.length; i++) {
            final int mode = i;
            boolean sel = PhoneState.cameraMode == i;
            Draw.center(g, MODES[i], sx + mw * i + mw / 2, my, sel ? 0xFFFFD60A : 0xFFAAAAAA);
            hits.add(new Hit(sx + mw * i, my - 4, mw, 16, () -> {
                PhoneState.cameraMode = mode;
                PhoneState.selfieCamera = (mode == 1);
            }));
        }

        if (CameraFeed.hasPhoto()) {
            Draw.tex(g, CameraFeed.PHOTO_ID, sx + 10, sy + sh - 42, 22, 22, CameraFeed.PREVIEW_W, CameraFeed.PREVIEW_H);
            hits.add(new Hit(sx + 10, sy + sh - 42, 22, 22, this::openLibrary));
        }

        int cx = sx + sw / 2;
        Draw.round(g, cx - 14, sy + sh - 44, 28, 28, 14, 0xFFFFFFFF);
        hits.add(new Hit(cx - 14, sy + sh - 44, 28, 28, () -> {
            PhoneState.photoFlashUntil = System.currentTimeMillis() + 180;
            PhoneState.photoDelayTicks = 2;
            this.onClose();
        }));

        btn(g, sx + sw - 34, sy + sh - 40, 24, 20, 0xFF2C2C2E, "FLP", 0xFFFFFFFF, () -> {
            PhoneState.selfieCamera = !PhoneState.selfieCamera;
            PhoneState.cameraMode = PhoneState.selfieCamera ? 1 : 0;
        });
    }

    // ------------------------------------------------------------ Library + Wallpaper Secimi
    private void library(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        Draw.text(g, "Library", sx + 10, sy + 20, 0xFF111111);
        int count = CameraFeed.galleryCount();
        if (count == 0) {
            Draw.center(g, "screenshots/ is empty", sx + sw / 2, sy + sh / 2 - 8, 0xFF8E8E93);
            Draw.center(g, "Take a photo with Camera!", sx + sw / 2, sy + sh / 2 + 6, 0xFF8E8E93);
            return;
        }
        if (selectedPhoto >= 0 && selectedPhoto < count) {
            Draw.tex(g, CameraFeed.galleryId(selectedPhoto), sx + 16, sy + 36, sw - 32, sh - 102, CameraFeed.WP_W, CameraFeed.WP_H);
            btn(g, sx + 10, sy + sh - 56, 44, 18, 0xFFE5E5EA, "< Back", 0xFF111111, () -> selectedPhoto = -1);
            btn(g, sx + 58, sy + sh - 56, sw - 68, 18, 0xFF0A84FF, "Set Wallpaper", 0xFFFFFFFF, () -> {
                CameraFeed.setWallpaperFromGallery(selectedPhoto);
                selectedPhoto = -1;
                page = PhoneState.setupDone ? Page.HOME : Page.SETUP;
            });
            return;
        }
        Draw.text(g, "Sec & Set Wallpaper:", sx + 10, sy + 32, 0xFF8E8E93);
        int cw = 38, ch = 72, gap = (sw - 3 * cw) / 4;
        for (int i = 0; i < count; i++) {
            final int idx = i;
            int px = sx + gap + (i % 3) * (cw + gap);
            int py = sy + 46 + (i / 3) * (ch + 10);
            Draw.tex(g, CameraFeed.galleryId(i), px, py, cw, ch, CameraFeed.WP_W, CameraFeed.WP_H);
            hits.add(new Hit(px, py, cw, ch, () -> selectedPhoto = idx));
        }
    }

    private void clock(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        Draw.centerScaled(g, LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")), sx + sw / 2, sy + sh / 2 - 20, 1.4f, 0xFF111111, false);
        Draw.center(g, LocalDate.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")), sx + sw / 2, sy + sh / 2 + 4, 0xFF8E8E93);
    }

    private void settings(GuiGraphicsExtractor g, int sx, int sy, int sw) {
        Draw.text(g, "Settings", sx + 10, sy + 20, 0xFF111111);

        Draw.round(g, sx + 8, sy + 36, sw - 16, 44, 8, 0xFFFFFFFF);
        Draw.text(g, "Do Not Disturb", sx + 14, sy + 44, 0xFF111111);
        btn(g, sx + sw - 46, sy + 40, 32, 15, PhoneState.dnd ? 0xFF34C759 : 0xFFD1D1D6,
                PhoneState.dnd ? "ON" : "OFF", 0xFFFFFFFF, () -> { PhoneState.dnd = !PhoneState.dnd; PhoneState.save(); });
        Draw.text(g, "Lock Screen", sx + 14, sy + 64, 0xFF111111);
        btn(g, sx + sw - 46, sy + 60, 32, 15, PhoneState.lockEnabled ? 0xFF34C759 : 0xFFD1D1D6,
                PhoneState.lockEnabled ? "ON" : "OFF", 0xFFFFFFFF, () -> { PhoneState.lockEnabled = !PhoneState.lockEnabled; PhoneState.save(); });

        Draw.text(g, "Wallpaper", sx + 10, sy + 88, 0xFF111111);
        for (int i = 1; i <= 4; i++) {
            final int wIdx = i;
            int wx = sx + 10 + (i - 1) * 32;
            Draw.tex(g, wp(i), wx, sy + 102, 28, 50, 150, 300);
            if (PhoneState.wallpaper == i) g.outline(wx - 1, sy + 101, 30, 52, 0xFF0A84FF);
            hits.add(new Hit(wx, sy + 102, 28, 50, () -> { PhoneState.wallpaper = wIdx; PhoneState.save(); }));
        }

        btn(g, sx + 10, sy + 160, (sw - 24) / 2, 20, 0xFFE5F1FF, "From PC", 0xFF0A84FF, CameraFeed::pickCustomWallpaperFromPC);
        btn(g, sx + 14 + (sw - 24) / 2, sy + 160, (sw - 24) / 2, 20, 0xFFE5E5EA, "Gallery", 0xFF111111, this::openLibrary);
        btn(g, sx + 10, sy + 186, sw - 20, 20, 0xFFE5E5EA, "Setup Wizard", 0xFF111111, () -> page = Page.SETUP);
        btn(g, sx + 10, sy + 212, sw - 20, 20, 0xFFE5E5EA, "Lock Phone", 0xFF111111, () -> {
            PhoneState.locked = true;
            page = Page.LOCK;
        });
    }

    // ------------------------------------------------------------ App Store & Uygulamalar
    private void appStore(GuiGraphicsExtractor g, int sx, int sy, int sw) {
        Draw.text(g, "App Store", sx + 10, sy + 20, 0xFF111111);
        int y = sy + 38;
        for (AppInfo app : STORE_APPS) {
            boolean installed = PhoneState.installedApps.contains(app.id());
            Draw.round(g, sx + 6, y - 2, sw - 12, 26, 7, 0xFFFFFFFF);
            Draw.icon(g, app.icon(), sx + 10, y, 22);
            Draw.text(g, app.label(), sx + 37, y + 7, 0xFF111111);
            btn(g, sx + sw - 48, y + 3, 38, 16, installed ? 0xFFE5F1FF : 0xFF0A84FF,
                    installed ? "OPEN" : "GET", installed ? 0xFF0A84FF : 0xFFFFFFFF, () -> {
                        if (!installed) { PhoneState.installedApps.add(app.id()); PhoneState.save(); }
                        else page = app.page();
                    });
            y += 30;
        }
    }

    private void notesApp(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        Draw.text(g, "Notes", sx + 10, sy + 20, 0xFF111111);
        btn(g, sx + sw - 54, sy + 18, 46, 14, 0xFFFFCC00, "+XYZ", 0xFF111111, () -> {
            var p = Minecraft.getInstance().player;
            if (p != null) {
                PhoneState.notes.add(0, String.format("%d, %d, %d", p.getBlockX(), p.getBlockY(), p.getBlockZ())); PhoneState.save();
            }
        });
        int y = sy + 42;
        for (int i = 0; i < PhoneState.notes.size() && y < sy + sh - 55; i++) {
            final int idx = i;
            Draw.round(g, sx + 8, y, sw - 16, 18, 5, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(PhoneState.notes.get(i), sw - 38), sx + 12, y + 5, 0xFF111111);
            btn(g, sx + sw - 22, y + 3, 12, 12, 0xFFFF3B30, "x", 0xFFFFFFFF, () -> { PhoneState.notes.remove(idx); PhoneState.save(); });
            y += 22;
        }
        Draw.round(g, sx + 6, sy + sh - 34, sw - 12, 18, 9, 0xFFE5E5EA);
        String shown = input.length() == 0 ? "New note..." : Draw.fit(input.toString(), sw - 44);
        Draw.text(g, shown, sx + 12, sy + sh - 29, input.length() == 0 ? 0xFF8E8E93 : 0xFF111111);
        btn(g, sx + sw - 30, sy + sh - 32, 20, 14, 0xFFFFCC00, "+", 0xFF111111, () -> {
            String t = input.toString().trim();
            if (!t.isEmpty()) { PhoneState.notes.add(0, t); input.setLength(0); PhoneState.save(); }
        });
    }

    private void coordsApp(GuiGraphicsExtractor g, int sx, int sy, int sw) {
        Draw.text(g, "Coords", sx + 10, sy + 20, 0xFF111111);
        var p = Minecraft.getInstance().player;
        if (p == null) return;
        int x = p.getBlockX(), y = p.getBlockY(), z = p.getBlockZ();
        boolean nether = p.level().dimension().identifier().getPath().contains("nether");
        Draw.round(g, sx + 8, sy + 40, sw - 16, 52, 8, 0xFFFFFFFF);
        Draw.text(g, "Pos: " + x + ", " + y + ", " + z, sx + 14, sy + 48, 0xFF111111);
        Draw.text(g, "Facing: " + p.getDirection().getName().toUpperCase(), sx + 14, sy + 62, 0xFF48484A);
        Draw.text(g, "Dim: " + (nether ? "Nether" : "Overworld"), sx + 14, sy + 76, 0xFF0A84FF);

        Draw.round(g, sx + 8, sy + 102, sw - 16, 44, 8, 0xFFE5F1FF);
        if (nether) {
            Draw.text(g, "Overworld Coords:", sx + 14, sy + 110, 0xFF0A84FF);
            Draw.text(g, (x * 8) + ", " + y + ", " + (z * 8), sx + 14, sy + 126, 0xFF111111);
        } else {
            Draw.text(g, "Nether Coords (/8):", sx + 14, sy + 110, 0xFFFF3B30);
            Draw.text(g, (x / 8) + ", " + y + ", " + (z / 8), sx + 14, sy + 126, 0xFF111111);
        }
    }

    private void calculatorApp(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        Draw.round(g, sx + 8, sy + 24, sw - 16, 32, 6, 0xFF1C1C1E);
        Draw.text(g, Draw.fit(calcDisplay, sw - 28), sx + 14, sy + 36, 0xFFFFFFFF);
        String[][] keys = {
            {"7", "8", "9", "/"},
            {"4", "5", "6", "*"},
            {"1", "2", "3", "-"},
            {"C", "0", "=", "+"},
            {"/64", "x64", "Shk", "."}
        };
        int bw = (sw - 26) / 4, bh = 22, gy = sy + 64;
        for (int r = 0; r < keys.length; r++) {
            for (int c = 0; c < 4; c++) {
                String k = keys[r][c];
                int col = (c == 3 || r == 4) ? 0xFFFF9F0A : (k.equals("C") ? 0xFFD1D1D6 : 0xFFE5E5EA);
                int tc = (c == 3 || r == 4) ? 0xFFFFFFFF : 0xFF111111;
                btn(g, sx + 8 + c * (bw + 3), gy + r * (bh + 4), bw, bh, col, k, tc, () -> pressCalc(k));
            }
        }
    }

    private void pressCalc(String k) {
        try {
            if (k.equals("C")) { calcDisplay = "0"; calcAcc = 0; calcOp = 0; return; }
            if (k.equals("/64")) { calcDisplay = String.valueOf((int) (Double.parseDouble(calcDisplay) / 64)); return; }
            if (k.equals("x64")) { calcDisplay = String.valueOf((long) (Double.parseDouble(calcDisplay) * 64)); return; }
            if (k.equals("Shk")) { calcDisplay = String.valueOf((int) (Double.parseDouble(calcDisplay) / 1728)); return; }
            if ("+-*/".contains(k)) {
                calcAcc = Double.parseDouble(calcDisplay);
                calcOp = k.charAt(0);
                calcClearNext = true;
            } else if (k.equals("=")) {
                double v = Double.parseDouble(calcDisplay);
                double res = switch (calcOp) {
                    case '+' -> calcAcc + v;
                    case '-' -> calcAcc - v;
                    case '*' -> calcAcc * v;
                    case '/' -> v == 0 ? 0 : calcAcc / v;
                    default -> v;
                };
                calcDisplay = res == (long) res ? String.valueOf((long) res) : String.format(Locale.US, "%.2f", res);
                calcOp = 0;
                calcClearNext = true;
            } else {
                if (calcClearNext || calcDisplay.equals("0")) { calcDisplay = k.equals(".") ? "0." : k; calcClearNext = false; }
                else if (calcDisplay.length() < 12) calcDisplay += k;
            }
        } catch (Exception ignored) { calcDisplay = "0"; }
    }

    private void musicApp(GuiGraphicsExtractor g, int sx, int sy, int sw) {
        Draw.text(g, "Music", sx + 10, sy + 20, 0xFF111111);
        record Disc(String name, SoundEvent sound) {}
        List<Disc> discs = List.of(
            new Disc("Pigstep", SoundEvents.MUSIC_DISC_PIGSTEP.value()),
            new Disc("Otherside", SoundEvents.MUSIC_DISC_OTHERSIDE.value()),
            new Disc("Cat", SoundEvents.MUSIC_DISC_CAT.value()),
            new Disc("Stal", SoundEvents.MUSIC_DISC_STAL.value()),
            new Disc("Wait", SoundEvents.MUSIC_DISC_WAIT.value())
        );
        int y = sy + 42;
        for (Disc d : discs) {
            boolean active = playingDisc.equals(d.name());
            Draw.round(g, sx + 8, y, sw - 16, 22, 6, active ? 0xFFFFE5EA : 0xFFFFFFFF);
            Draw.text(g, d.name(), sx + 14, y + 7, 0xFF111111);
            btn(g, sx + sw - 42, y + 3, 30, 16, active ? 0xFFFF3B30 : 0xFFFA2D48,
                    active ? "STOP" : "PLAY", 0xFFFFFFFF, () -> {
                        if (active) { Compat.stopMusic(); playingDisc = ""; }
                        else { Compat.playDisc(d.sound()); playingDisc = d.name(); }
                    });
            y += 26;
        }
    }

    private void weatherApp(GuiGraphicsExtractor g, int sx, int sy, int sw) {
        Draw.text(g, "Weather", sx + 10, sy + 20, 0xFF111111);
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        long clock = level.getOverworldClockTime();
        long day = clock / 24000L + 1;
        long tod = clock % 24000L;
        String w = level.isThundering() ? "Thunder" : (level.isRaining() ? "Rain" : "Clear");
        String part = tod < 6000 ? "Morning" : (tod < 12000 ? "Noon" : (tod < 18000 ? "Evening" : "Night"));
        Draw.round(g, sx + 8, sy + 42, sw - 16, 68, 10, 0xFF3898FF);
        Draw.center(g, w, sx + sw / 2, sy + 54, 0xFFFFFFFF);
        Draw.center(g, "Day " + day + " - " + part, sx + sw / 2, sy + 72, 0xFFE5F1FF);
        Draw.center(g, "Moon Phase: " + (((day - 1) % 8) + 1) + "/8", sx + sw / 2, sy + 90, 0xFFE5F1FF);
    }

    private void gameApp(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        long now = System.currentTimeMillis();
        int level = 1 + gameScore / 5;
        long tickMs = Math.max(18L, 45L - gameScore);
        if (!gameOver && now - lastGameTick > tickMs) {
            lastGameTick = now;
            int step = 4 + Math.min(10, gameScore / 3);
            obsY += step;
            if (obs2Lane >= 0) obs2Y += step;
            if (obsY > sh - 55) {
                obsY = 24;
                obsLane = (int) ((now / 13) % 3);
                if (gameScore >= 5) {
                    obs2Lane = (obsLane + 1 + (int) (now % 2)) % 3;
                    obs2Y = 24;
                } else {
                    obs2Lane = -1;
                }
                gameScore++;
                if (gameScore > gameBest) gameBest = gameScore;
            }
            if ((obsY > sh - 80 && obsY < sh - 58 && obsLane == gameLane)
                    || (obs2Lane >= 0 && obs2Y > sh - 80 && obs2Y < sh - 58 && obs2Lane == gameLane)) {
                gameOver = true;
            }
        }
        Draw.scaled(g, "Score:" + gameScore, sx + 8, sy + 20, 0.80f, 0xFFFFFFFF, false);
        Draw.centerScaled(g, "Lv." + level, sx + sw / 2, sy + 20, 0.80f, 0xFF64D2FF, false);
        Draw.scaled(g, "Best:" + gameBest, sx + sw - 48, sy + 20, 0.80f, 0xFFFFD60A, false);
        int lw = (sw - 20) / 3;
        for (int i = 0; i < 3; i++) {
            int lx = sx + 10 + i * lw;
            g.fill(lx + lw / 2 - 1, sy + 36, lx + lw / 2 + 1, sy + sh - 46, 0x44FFFFFF);
            final int lane = i;
            hits.add(new Hit(lx, sy + 36, lw, sh - 82, () -> { if (!gameOver) gameLane = lane; }));
        }
        Draw.round(g, sx + 14 + obsLane * lw, sy + obsY, lw - 8, 16, 4, 0xFFFF3B30);
        if (obs2Lane >= 0) Draw.round(g, sx + 14 + obs2Lane * lw, sy + obs2Y, lw - 8, 16, 4, 0xFFFF9F0A);
        Draw.round(g, sx + 14 + gameLane * lw, sy + sh - 74, lw - 8, 16, 4, 0xFF34C759);
        if (gameOver) {
            Draw.round(g, sx + 20, sy + sh / 2 - 22, sw - 40, 44, 8, 0xDD000000);
            Draw.center(g, "GAME OVER!", sx + sw / 2, sy + sh / 2 - 14, 0xFFFF3B30);
            btn(g, sx + sw / 2 - 30, sy + sh / 2 + 2, 60, 14, 0xFF34C759, "RETRY", 0xFFFFFFFF, () -> {
                gameScore = 0; obsY = 24; obs2Lane = -1; obs2Y = 24; gameOver = false;
            });
        }
    }

    // ------------------------------------------------------------ Arama ekranlari (referans gorsel stili)
    private void incoming(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        var e = PhoneState.incoming;
        if (e == null) return;
        if (e.video() && CameraFeed.hasPreview()) {
            Draw.tex(g, CameraFeed.PREVIEW_ID, sx + 2, sy + 16, sw - 4, sh - 22, CameraFeed.PREVIEW_W, CameraFeed.PREVIEW_H);
        } else {
            Compat.head(g, e.otherPlayer(), sx + sw / 2 - 24, sy + 64, 48);
        }
        Draw.centerShadow(g, e.otherName(), sx + sw / 2, sy + 24, 0xFFFFFFFF);
        Draw.centerShadow(g, e.video() ? "FaceTime Video" : "Voice Call", sx + sw / 2, sy + 37, 0xFFE5E5EA);
        btn(g, sx + 22, sy + sh - 70, 34, 34, 0xFFFF3B30, "X", 0xFFFFFFFF, () -> {
            ClientPlayNetworking.send(new CallAction(Kind.DECLINE, e.otherPlayer(), e.video()));
            PhoneState.incoming = null;
        });
        Draw.centerShadow(g, "Decline", sx + 39, sy + sh - 32, 0xFFFFFFFF);
        btn(g, sx + sw - 56, sy + sh - 70, 34, 34, 0xFF34C759, "OK", 0xFFFFFFFF, () -> {
            ClientPlayNetworking.send(new CallAction(Kind.ACCEPT, e.otherPlayer(), e.video()));
            PhoneState.callWith = e.otherPlayer();
            PhoneState.callName = e.otherName();
            PhoneState.callVideo = e.video();
            PhoneState.callStart = System.currentTimeMillis();
            PhoneState.recentCalls.add(0, new PhoneState.CallLog(e.otherPlayer(), e.otherName(), e.video(), false, System.currentTimeMillis()));
            PhoneState.incoming = null;
            camOn = e.video();
            ClientPlayNetworking.send(new CallMediaState(PhoneState.callWith, camOn, muted));
            page = Page.INCALL;
        });
        Draw.centerShadow(g, "Accept", sx + sw - 39, sy + sh - 32, 0xFFFFFFFF);
    }

    private void inCall(GuiGraphicsExtractor g, int sx, int sy, int sw, int sh) {
        if (PhoneState.callWith == null && PhoneState.callBusy && PhoneState.lastCallWith != null) {
            Draw.round(g, sx + 4, sy + 18, sw - 8, sh - 32, 8, 0xFF1C1F26);
            Compat.head(g, PhoneState.lastCallWith, sx + sw / 2 - 22, sy + 52, 44);
            Draw.centerShadow(g, PhoneState.lastCallName, sx + sw / 2, sy + 104, 0xFFFFFFFF);
            Draw.center(g, "Line Busy", sx + sw / 2, sy + 120, 0xFFFF453A);
            Draw.centerScaled(g, "Call declined", sx + sw / 2, sy + 134, 0.80f, 0xFFB0B4BC, false);

            btn(g, sx + 18, sy + sh - 108, sw - 36, 22, 0xFF0A84FF, "Message", 0xFFFFFFFF, () -> {
                PhoneState.callBusy = false;
                openChat(PhoneState.lastCallWith, PhoneState.lastCallName);
            });
            btn(g, sx + 18, sy + sh - 80, sw - 36, 22, 0xFF34C759, "Call Again", 0xFFFFFFFF, () ->
                startCall(PhoneState.lastCallWith, PhoneState.lastCallName, PhoneState.lastCallVideo));
            btn(g, sx + 18, sy + sh - 52, sw - 36, 22, 0xFF3A3F4B, "Close", 0xFFFFFFFF, () -> {
                PhoneState.callBusy = false;
                page = Page.HOME;
            });
            return;
        }
        UUID who = PhoneState.callWith;
        if (who == null) return;

        if (PhoneState.remoteCamOn && CameraFeed.hasRemote()) {
            Draw.tex(g, CameraFeed.REMOTE_ID, sx + 4, sy + 18, sw - 8, sh - 122, CameraFeed.NET_W, CameraFeed.NET_H);
        } else {
            Draw.round(g, sx + 4, sy + 18, sw - 8, sh - 122, 8, 0xFF1C1F26);
            Compat.head(g, who, sx + sw / 2 - 22, sy + 72, 44);
            Draw.centerScaled(g, PhoneState.callName + "'s camera is off", sx + sw / 2, sy + 122, 0.72f, 0xFFB0B4BC, false);
        }

        if (camOn && CameraFeed.hasPreview()) {
            int pw = 34, ph = 50, px = sx + sw - pw - 8, py = sy + 22;
            Draw.tex(g, CameraFeed.PREVIEW_ID, px, py, pw, ph, CameraFeed.PREVIEW_W, CameraFeed.PREVIEW_H);
            g.outline(px, py, pw, ph, 0x99FFFFFF);
        }

        Draw.centerShadow(g, PhoneState.callName, sx + sw / 2, sy + 24, 0xFFFFFFFF);
        long start = PhoneState.callStart;
        String status = start == 0 ? "Calling..." : String.format("%02d:%02d", (System.currentTimeMillis() - start) / 60000, (System.currentTimeMillis() - start) / 1000 % 60);
        Draw.centerScaled(g, status, sx + sw / 2, sy + 36, 0.80f, 0xFFD1D1D6, true);

        String[] labels = {"mute", "speaker", "camera", "flip", "message"};
        boolean[] on = {muted, speaker, camOn, PhoneState.selfieCamera, false};
        int bw = 22, gap = (sw - 5 * bw) / 6;
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            int bx = sx + gap + i * (bw + gap), by = sy + sh - 98;
            btn(g, bx, by, bw, bw, on[i] ? 0xFFFFFFFF : 0xFF3A3F4B, null, 0, () -> {
                switch (idx) {
                    case 0 -> { muted = !muted; ClientPlayNetworking.send(new CallMediaState(who, camOn, muted)); }
                    case 1 -> speaker = !speaker;
                    case 2 -> { camOn = !camOn; ClientPlayNetworking.send(new CallMediaState(who, camOn, muted)); }
                    case 3 -> PhoneState.selfieCamera = !PhoneState.selfieCamera;
                    case 4 -> openChat(PhoneState.callWith, PhoneState.callName);
                    default -> {}
                }
            });
            Draw.drawCallIcon(g, i, bx + bw / 2, by + bw / 2, on[i] ? 0xFF111111 : 0xFFFFFFFF);
            Draw.centerScaled(g, labels[i], bx + bw / 2, by + bw + 4, 0.60f, 0xFFD1D1D6, false);
        }
        btn(g, sx + sw / 2 - 16, sy + sh - 56, 32, 32, 0xFFFF3B30, null, 0xFFFFFFFF, () -> {
            ClientPlayNetworking.send(new CallAction(Kind.END, who, PhoneState.callVideo));
            PhoneState.clearCall();
            CameraFeed.clearRemote();
            page = Page.HOME;
        });
        Draw.drawCallIcon(g, 5, sx + sw / 2, sy + sh - 40, 0xFFFFFFFF);
        Draw.centerScaled(g, "end", sx + sw / 2, sy + sh - 21, 0.70f, 0xFFD1D1D6, false);
    }

    // ------------------------------------------------------------ Eylemler
    private void startCall(UUID id, String name, boolean video) {
        PhoneState.callBusy = false;
        ClientPlayNetworking.send(new CallAction(Kind.INVITE, id, video));
        PhoneState.callWith = id;
        PhoneState.callName = name;
        PhoneState.callVideo = video;
        PhoneState.callStart = 0;
        PhoneState.recentCalls.add(0, new PhoneState.CallLog(id, name, video, false, System.currentTimeMillis()));
        camOn = video;
        ClientPlayNetworking.send(new CallMediaState(id, camOn, muted));
        page = Page.INCALL;
    }

    private void openChat(UUID id, String name) {
        chatWith = id; chatName = name; input.setLength(0); page = Page.CHAT;
    }

    private void sendMessage() {
        String text = input.toString().trim();
        if (text.isEmpty() || chatWith == null) return;
        ClientPlayNetworking.send(new ChatPacket(chatWith, "", text));
        PhoneState.chats.computeIfAbsent(chatWith, k -> new ArrayList<>()).add(new PhoneState.Msg(true, text));
        input.setLength(0);
    }

    // ------------------------------------------------------------ Girdi
    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            double lx = (e.x() - ox) / uiScale;
            double ly = (e.y() - oy) / uiScale;
            if (page == Page.LOCK) {
                dragStartY = ly;
                dragCurY = ly;
            }
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (lx >= h.x() && lx < h.x() + h.w() && ly >= h.y() && ly < h.y() + h.h()) {
                    h.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (page == Page.LOCK && dragStartY >= 0) {
            dragCurY = (e.y() - oy) / uiScale;
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        double ly = (e.y() - oy) / uiScale;
        if (page == Page.LOCK && dragStartY >= 0 && dragStartY - ly > 22) {
            PhoneState.locked = false;
            page = PhoneState.setupDone ? Page.HOME : Page.SETUP;
            dragStartY = -1;
            dragCurY = -1;
            return true;
        }
        dragStartY = -1;
        dragCurY = -1;
        return super.mouseReleased(e);
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        if ((page == Page.CHAT || page == Page.NOTES) && input.length() < 80) {
            input.appendCodePoint(e.codepoint());
            return true;
        }
        return super.charTyped(e);
    }

    @Override
    public boolean keyReleased(KeyEvent e) {
        setMoveKey(e, false);
        return super.keyReleased(e);
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        int k = e.key();
        if (page != Page.CHAT && page != Page.NOTES && page != Page.GAME) {
            setMoveKey(e, true);
        }
        if (page == Page.GAME && !gameOver) {
            if (k == InputConstants.KEY_LEFT || k == InputConstants.KEY_A) { gameLane = Math.max(0, gameLane - 1); return true; }
            if (k == InputConstants.KEY_RIGHT || k == InputConstants.KEY_D) { gameLane = Math.min(2, gameLane + 1); return true; }
        }
        if (page == Page.CHAT || page == Page.NOTES) {
            if (k == InputConstants.KEY_BACKSPACE && input.length() > 0) { input.setLength(input.length() - 1); return true; }
            if ((k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER) && page == Page.CHAT) { sendMessage(); return true; }
            if (k == InputConstants.KEY_ESCAPE) { page = (page == Page.CHAT ? Page.MESSAGES : Page.HOME); return true; }
        } else if (k == InputConstants.KEY_ESCAPE && page != Page.HOME && page != Page.LOCK && page != Page.SETUP && page != Page.INCOMING && page != Page.INCALL) {
            page = Page.HOME; return true;
        }
        return super.keyPressed(e);
    }
}
