package dev.contacts.client;

import dev.contacts.net.CallPackets.CallEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.client.Minecraft;

/** Client tarafi telefon durumu (sohbetler, arama, bildirim, App Store, kilit ekrani + kalici kayit). */
public final class PhoneState {
    private PhoneState() {}

    public record Msg(boolean mine, String text) {}
    /** Ust banner. call=true ise arama bitene kadar kalir. */
    public record Notice(UUID who, String name, String text, boolean call, long until) {}
    public record CallLog(UUID who, String name, boolean video, boolean missed, long time) {}

    public static final Map<UUID, List<Msg>> chats = new HashMap<>();
    public static final List<CallLog> recentCalls = new ArrayList<>();
    public static final Set<String> installedApps = new LinkedHashSet<>();
    public static final List<String> notes = new ArrayList<>(List.of("Base: 120, 64, -45"));

    public static CallEvent incoming;          // cevaplanmayi bekleyen arama
    public static UUID callWith;               // aktif/calan arama
    public static String callName = "";
    public static boolean callVideo;
    public static long callStart;              // 0 = hala caliyor
    public static boolean remoteCamOn;
    public static boolean remoteMuted;
    public static boolean callBusy;
    public static UUID lastCallWith;
    public static String lastCallName = "";
    public static boolean lastCallVideo;

    public static Notice notice;
    public static Notice lockNotice;           // kilit ekranindaki son bildirim karti
    public static boolean setupDone = false;
    public static boolean lockEnabled = true;
    public static boolean locked = true;       // telefon kilitli baslar (Swipe to unlock)
    public static boolean dnd;                 // rahatsiz etme
    public static int wallpaper = 1;           // 0 = custom, 1..4 = built-in
    public static int cameraMode = 0;          // 0 PHOTO, 1 SELFIE, 2 PORTRAIT
    public static boolean selfieCamera = false;
    public static long photoFlashUntil = 0;
    public static int photoDelayTicks = -1;    // ekran kapandiktan sonra cekim

    public static void clearCall() {
        callWith = null;
        callStart = 0;
        remoteCamOn = false;
        remoteMuted = false;
    }

    private static File stateFile() {
        File cfg = new File(Minecraft.getInstance().gameDirectory, "config");
        if (!cfg.exists()) cfg.mkdirs();
        return new File(cfg, "contacts_state.properties");
    }

    public static File customWallpaperFile() {
        File cfg = new File(Minecraft.getInstance().gameDirectory, "config");
        if (!cfg.exists()) cfg.mkdirs();
        return new File(cfg, "contacts_custom_wp.png");
    }

    public static void save() {
        try {
            Properties props = new Properties();
            props.setProperty("setupDone", Boolean.toString(setupDone));
            props.setProperty("lockEnabled", Boolean.toString(lockEnabled));
            props.setProperty("dnd", Boolean.toString(dnd));
            props.setProperty("wallpaper", Integer.toString(wallpaper));
            props.setProperty("installedApps", String.join(",", installedApps));
            props.setProperty("notesCount", Integer.toString(notes.size()));
            for (int i = 0; i < notes.size(); i++) {
                props.setProperty("note." + i, notes.get(i));
            }
            try (FileOutputStream fos = new FileOutputStream(stateFile())) {
                props.store(fos, "Contacts Mod Client State");
            }
        } catch (Exception ignored) {}
    }

    public static void load() {
        File f = stateFile();
        if (!f.isFile()) return;
        try (FileInputStream fis = new FileInputStream(f)) {
            Properties props = new Properties();
            props.load(new java.io.InputStreamReader(fis, StandardCharsets.UTF_8));
            setupDone = Boolean.parseBoolean(props.getProperty("setupDone", "false"));
            lockEnabled = Boolean.parseBoolean(props.getProperty("lockEnabled", "true"));
            dnd = Boolean.parseBoolean(props.getProperty("dnd", "false"));
            wallpaper = Integer.parseInt(props.getProperty("wallpaper", "1"));
            if (!lockEnabled) locked = false;

            installedApps.clear();
            String apps = props.getProperty("installedApps", "");
            if (!apps.isBlank()) {
                for (String s : apps.split(",")) {
                    String t = s.trim();
                    if (!t.isEmpty()) installedApps.add(t);
                }
            }

            int nc = Integer.parseInt(props.getProperty("notesCount", "-1"));
            if (nc >= 0) {
                notes.clear();
                for (int i = 0; i < nc; i++) {
                    String n = props.getProperty("note." + i);
                    if (n != null) notes.add(n);
                }
            }
        } catch (Exception ignored) {}
    }
}
