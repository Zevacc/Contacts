package dev.contacts.net;

import dev.contacts.Contacts;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** FaceTime canli kamera karesi (RGB565). Client->Sunucu: other=hedef. Sunucu->Client: other=gonderen. */
public record VideoFramePacket(UUID other, int width, int height, byte[] rgb565) implements CustomPacketPayload {
    public static final Type<VideoFramePacket> TYPE = new Type<>(Contacts.id("video_frame"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VideoFramePacket> CODEC = StreamCodec.composite(
            net.minecraft.core.UUIDUtil.STREAM_CODEC, VideoFramePacket::other,
            ByteBufCodecs.VAR_INT, VideoFramePacket::width,
            ByteBufCodecs.VAR_INT, VideoFramePacket::height,
            ByteBufCodecs.byteArray(16384), VideoFramePacket::rgb565,
            VideoFramePacket::new);

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
