package dev.contacts.voice;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import dev.contacts.Contacts;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simple Voice Chat eklentisi:
 * Aktif telefon / FaceTime gorusmesindeki iki oyuncunun sesini mesafeden bagimsiz olarak birbirine iletir.
 */
public class ContactsVoicePlugin implements VoicechatPlugin {
    private static final Map<UUID, StaticAudioChannel> CHANNELS = new ConcurrentHashMap<>();

    @Override
    public String getPluginId() {
        return Contacts.MOD_ID;
    }

    @Override
    public void initialize(VoicechatApi api) {
        // Init
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicPacket);
        registration.registerEvent(PlayerDisconnectedEvent.class, e -> CHANNELS.remove(e.getPlayerUuid()));
    }

    private void onMicPacket(MicrophonePacketEvent event) {
        VoicechatConnection sender = event.getSenderConnection();
        if (sender == null || sender.getPlayer() == null) return;

        UUID senderId = sender.getPlayer().getUuid();
        if (Contacts.MUTED_PLAYERS.contains(senderId)) return;

        UUID partnerId = Contacts.ACTIVE_CALLS.get(senderId);
        if (partnerId == null) return;

        VoicechatServerApi api = event.getVoicechat();
        VoicechatConnection target = api.getConnectionOf(partnerId);
        if (target == null) return;

        StaticAudioChannel channel = CHANNELS.computeIfAbsent(partnerId, id -> {
            UUID channelId = UUID.nameUUIDFromBytes(("contacts-call-" + id).getBytes(StandardCharsets.UTF_8));
            StaticAudioChannel ch = api.createStaticAudioChannel(channelId);
            if (ch != null) ch.addTarget(target);
            return ch;
        });

        if (channel != null) {
            channel.addTarget(target);
            channel.send(event.getPacket().getOpusEncodedData());
        }
    }
}
