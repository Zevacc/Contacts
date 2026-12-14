package dev.contacts;

import com.mojang.brigadier.arguments.BoolArgumentType;
import dev.contacts.net.CallPackets.CallAction;
import dev.contacts.net.CallPackets.CallEvent;
import dev.contacts.net.CallPackets.CallMediaState;
import dev.contacts.net.CallPackets.Kind;
import dev.contacts.net.ChatPacket;
import dev.contacts.net.VideoFramePacket;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public class Contacts implements ModInitializer {
    public static final String MOD_ID = "contacts";
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(MOD_ID, path); }

    public static final ResourceKey<Item> PHONE_KEY = ResourceKey.create(Registries.ITEM, id("phone"));
    public static final Item PHONE_ITEM = Registry.register(
            BuiltInRegistries.ITEM,
            PHONE_KEY,
            new PhoneItem(new Item.Properties().setId(PHONE_KEY).stacksTo(1)));

    public static final Identifier NOTIFICATION_SOUND_ID = id("notification");
    public static final SoundEvent NOTIFICATION_SOUND = Registry.register(
            BuiltInRegistries.SOUND_EVENT,
            NOTIFICATION_SOUND_ID,
            SoundEvent.createVariableRangeEvent(NOTIFICATION_SOUND_ID));

    /** Aktif sesli/goruntulu arama eslesmeleri: oyuncu -> karsi taraf. */
    public static final Map<UUID, UUID> ACTIVE_CALLS = new ConcurrentHashMap<>();
    /** Mikrofonu kapali oyuncular. */
    public static final Set<UUID> MUTED_PLAYERS = ConcurrentHashMap.newKeySet();

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(CallEvent.TYPE, CallEvent.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CallAction.TYPE, CallAction.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(CallMediaState.TYPE, CallMediaState.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CallMediaState.TYPE, CallMediaState.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ChatPacket.TYPE, ChatPacket.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ChatPacket.TYPE, ChatPacket.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(VideoFramePacket.TYPE, VideoFramePacket.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(VideoFramePacket.TYPE, VideoFramePacket.CODEC);

        // Oyuna ilk giriste oyuncuya Contacts esyasi ver.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (player.addTag("contacts_starter")) {
                player.getInventory().add(new ItemStack(PHONE_ITEM));
            }
        });

        // Oyuncu cikinca aktif aramayi temizle.
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.getPlayer().getUUID();
            MUTED_PLAYERS.remove(id);
            UUID partner = ACTIVE_CALLS.remove(id);
            if (partner != null) {
                ACTIVE_CALLS.remove(partner, id);
                ServerPlayer p = server.getPlayerList().getPlayer(partner);
                if (p != null) {
                    ServerPlayNetworking.send(p, new CallEvent(Kind.END, id, handler.getPlayer().getGameProfile().name(), false));
                }
            }
        });

        // Mesaj iletimi
        ServerPlayNetworking.registerGlobalReceiver(ChatPacket.TYPE, (payload, ctx) -> {
            ServerPlayer from = ctx.player();
            ServerPlayer to = ctx.server().getPlayerList().getPlayer(payload.other());
            if (to == null) return;
            String text = payload.text().length() > 200 ? payload.text().substring(0, 200) : payload.text();
            ServerPlayNetworking.send(to, new ChatPacket(from.getUUID(), from.getGameProfile().name(), text));
        });

        // Arama sinyalleri + aktif arama kaydi (Voice Chat koprusu icin)
        ServerPlayNetworking.registerGlobalReceiver(CallAction.TYPE, (payload, ctx) -> {
            ServerPlayer from = ctx.player();
            UUID fromId = from.getUUID();
            UUID targetId = payload.target();
            if (payload.kind() == Kind.ACCEPT) {
                ACTIVE_CALLS.put(fromId, targetId);
                ACTIVE_CALLS.put(targetId, fromId);
                MUTED_PLAYERS.remove(fromId);
                MUTED_PLAYERS.remove(targetId);
            } else if (payload.kind() == Kind.END || payload.kind() == Kind.DECLINE) {
                ACTIVE_CALLS.remove(fromId);
                ACTIVE_CALLS.remove(targetId, fromId);
                MUTED_PLAYERS.remove(fromId);
            }
            ServerPlayer to = ctx.server().getPlayerList().getPlayer(targetId);
            if (to == null) return;
            ServerPlayNetworking.send(to, new CallEvent(
                    payload.kind(), fromId, from.getGameProfile().name(), payload.video()));
        });

        // Mute / kamera acik-kapali durumu
        ServerPlayNetworking.registerGlobalReceiver(CallMediaState.TYPE, (payload, ctx) -> {
            ServerPlayer from = ctx.player();
            UUID fromId = from.getUUID();
            if (payload.muted()) MUTED_PLAYERS.add(fromId);
            else MUTED_PLAYERS.remove(fromId);
            ServerPlayer to = ctx.server().getPlayerList().getPlayer(payload.other());
            if (to != null) {
                ServerPlayNetworking.send(to, new CallMediaState(fromId, payload.camOn(), payload.muted()));
            }
        });

        // FaceTime canli video karesi iletimi
        ServerPlayNetworking.registerGlobalReceiver(VideoFramePacket.TYPE, (payload, ctx) -> {
            ServerPlayer from = ctx.player();
            UUID fromId = from.getUUID();
            UUID activePartner = ACTIVE_CALLS.get(fromId);
            if (activePartner == null || !activePartner.equals(payload.other())) return;
            ServerPlayer to = ctx.server().getPlayerList().getPlayer(activePartner);
            if (to != null) {
                ServerPlayNetworking.send(to, new VideoFramePacket(fromId, payload.width(), payload.height(), payload.rgb565()));
            }
        });

        // Komutlar: /phonecall <oyuncu> [goruntulu] ve /phonegive
        CommandRegistrationCallback.EVENT.register((dispatcher, buildCtx, env) -> {
            dispatcher.register(Commands.literal("phonecall")
                .then(Commands.argument("player", EntityArgument.player())
                    .executes(c -> call(c.getSource().getPlayerOrException(),
                            EntityArgument.getPlayer(c, "player"), false))
                    .then(Commands.argument("video", BoolArgumentType.bool())
                        .executes(c -> call(c.getSource().getPlayerOrException(),
                            EntityArgument.getPlayer(c, "player"), BoolArgumentType.getBool(c, "video"))))));
            dispatcher.register(Commands.literal("phonegive")
                .executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    p.getInventory().add(new ItemStack(PHONE_ITEM));
                    return 1;
                }));
        });
    }

    private static int call(ServerPlayer from, ServerPlayer to, boolean video) {
        ServerPlayNetworking.send(to, new CallEvent(Kind.INVITE, from.getUUID(),
                from.getGameProfile().name(), video));
        return 1;
    }
}
