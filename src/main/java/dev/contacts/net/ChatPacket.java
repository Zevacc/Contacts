package dev.contacts.net;

import dev.contacts.Contacts;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Mesaj. Client->Sunucu: other = alici. Sunucu->Client: other = gonderen. */
public record ChatPacket(UUID other, String name, String text) implements CustomPacketPayload {
    public static final Type<ChatPacket> TYPE = new Type<>(Contacts.id("chat"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ChatPacket> CODEC = StreamCodec.composite(
            net.minecraft.core.UUIDUtil.STREAM_CODEC, ChatPacket::other,
            ByteBufCodecs.STRING_UTF8, ChatPacket::name,
            ByteBufCodecs.STRING_UTF8, ChatPacket::text,
            ChatPacket::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
