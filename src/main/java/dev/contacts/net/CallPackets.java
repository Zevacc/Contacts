package dev.contacts.net;

import dev.contacts.Contacts;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Arama sinyalleri ve medya durumlari. */
public final class CallPackets {
    private CallPackets() {}

    public enum Kind { INVITE, ACCEPT, DECLINE, END }

    /** Sunucu -> Client: sana gelen bildirim (arama vs). */
    public record CallEvent(Kind kind, UUID otherPlayer, String otherName, boolean video)
            implements CustomPacketPayload {
        public static final Type<CallEvent> TYPE = new Type<>(Contacts.id("call_event"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CallEvent> CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(i -> Kind.values()[i], Kind::ordinal), CallEvent::kind,
                net.minecraft.core.UUIDUtil.STREAM_CODEC, CallEvent::otherPlayer,
                ByteBufCodecs.STRING_UTF8, CallEvent::otherName,
                ByteBufCodecs.BOOL, CallEvent::video,
                CallEvent::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client -> Sunucu: arama istegi / cevap. */
    public record CallAction(Kind kind, UUID target, boolean video) implements CustomPacketPayload {
        public static final Type<CallAction> TYPE = new Type<>(Contacts.id("call_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CallAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(i -> Kind.values()[i], Kind::ordinal), CallAction::kind,
                net.minecraft.core.UUIDUtil.STREAM_CODEC, CallAction::target,
                ByteBufCodecs.BOOL, CallAction::video,
                CallAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client <-> Sunucu: mikrofon (mute) ve kamera acik/kapali durumu. */
    public record CallMediaState(UUID other, boolean camOn, boolean muted) implements CustomPacketPayload {
        public static final Type<CallMediaState> TYPE = new Type<>(Contacts.id("call_media"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CallMediaState> CODEC = StreamCodec.composite(
                net.minecraft.core.UUIDUtil.STREAM_CODEC, CallMediaState::other,
                ByteBufCodecs.BOOL, CallMediaState::camOn,
                ByteBufCodecs.BOOL, CallMediaState::muted,
                CallMediaState::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
