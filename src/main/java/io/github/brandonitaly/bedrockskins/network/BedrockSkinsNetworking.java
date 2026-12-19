package io.github.brandonitaly.bedrockskins.network;

import io.github.brandonitaly.bedrockskins.pack.model.SkinId;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class BedrockSkinsNetworking {
    private BedrockSkinsNetworking() {}
    public static final String STOP_EMOTE_ID = "bedrockskins:stop";

    private static final HexFormat HEX = HexFormat.of();
    private static final byte[] EMPTY_BYTES = new byte[0];

    private static String nullToEmpty(String s) { return s == null ? "" : s; }
    private static byte[] nullToEmpty(byte[] b) { return b == null ? EMPTY_BYTES : b; }

    private static final StreamCodec<RegistryFriendlyByteBuf, SkinId> OPTIONAL_SKIN_ID_CODEC = new StreamCodec<>() {
        @Override
        public void encode(RegistryFriendlyByteBuf buf, SkinId skinId) {
            buf.writeBoolean(skinId != null);
            if (skinId != null) buf.writeUtf(skinId.toString(), 256);
        }

        @Override
        public SkinId decode(RegistryFriendlyByteBuf buf) {
            return buf.readBoolean() ? SkinId.parse(buf.readUtf(256)) : null;
        }
    };

    // GZIP compress the JSON geometry string
    private static final StreamCodec<RegistryFriendlyByteBuf, String> COMPRESSED_GEOMETRY_CODEC = new StreamCodec<>() {
        @Override
        public void encode(RegistryFriendlyByteBuf buf, String string) {
            if (string == null || string.isEmpty()) {
                buf.writeByteArray(EMPTY_BYTES);
                return;
            }
            byte[] geometryBytes = string.getBytes(StandardCharsets.UTF_8);
            if (geometryBytes.length > 1_048_576) throw new EncoderException("Geometry JSON too large");
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream(1024);
                try (GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
                    gzip.write(geometryBytes);
                }
                if (baos.size() > 262_144) throw new EncoderException("Compressed geometry too large");
                buf.writeByteArray(baos.toByteArray());
            } catch (IOException e) {
                buf.writeByteArray(EMPTY_BYTES);
            }
        }

        @Override
        public String decode(RegistryFriendlyByteBuf buf) {
            byte[] bytes = buf.readByteArray(262_144);
            if (bytes.length == 0) return "";
            
            try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                // Cap decompressed output at 1 MiB
                byte[] uncompressed = gzip.readNBytes(1_048_576);
                if (gzip.read() != -1) {
                    throw new DecoderException("Geometry JSON exceeded maximum safe length!");
                }
                return new String(uncompressed, StandardCharsets.UTF_8);
            } catch (IOException e) {
                return "";
            }
        }
    };

    // Skin Update Payload (Server -> Client)
    public record SkinUpdatePayload(UUID uuid, SkinId skinId, String geometry, byte[] textureData, byte[] capeData) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SkinUpdatePayload> ID = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("bedrockskins", "skin_update"));
        
        public static final StreamCodec<RegistryFriendlyByteBuf, SkinUpdatePayload> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, SkinUpdatePayload::uuid,
            OPTIONAL_SKIN_ID_CODEC, SkinUpdatePayload::skinId,
            COMPRESSED_GEOMETRY_CODEC, SkinUpdatePayload::geometry,
            ByteBufCodecs.byteArray(1_048_576), SkinUpdatePayload::textureData,
            ByteBufCodecs.byteArray(262_144), SkinUpdatePayload::capeData,
            SkinUpdatePayload::new
        );

        public SkinUpdatePayload {
            geometry = nullToEmpty(geometry);
            textureData = nullToEmpty(textureData);
            capeData = nullToEmpty(capeData);
        }

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return ID; }
    }

    // Set Skin Payload (Client -> Server)
    public record SetSkinPayload(SkinId skinId, String geometry, byte[] textureData, byte[] capeData) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SetSkinPayload> ID = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("bedrockskins", "set_skin"));
        
        public static final StreamCodec<RegistryFriendlyByteBuf, SetSkinPayload> CODEC = StreamCodec.composite(
            OPTIONAL_SKIN_ID_CODEC, SetSkinPayload::skinId,
            COMPRESSED_GEOMETRY_CODEC, SetSkinPayload::geometry,
            ByteBufCodecs.byteArray(1_048_576), SetSkinPayload::textureData,
            ByteBufCodecs.byteArray(262_144), SetSkinPayload::capeData,
            SetSkinPayload::new
        );

        public SetSkinPayload {
            geometry = nullToEmpty(geometry);
            textureData = nullToEmpty(textureData);
            capeData = nullToEmpty(capeData);
        }

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return ID; }
    }

    private static final StreamCodec<ByteBuf, String> HASH_CODEC = ByteBufCodecs.stringUtf8(256);

    public static String computeHash(String geometry, byte[] textureData) {
        return computeHash(geometry, textureData, null);
    }

    public static String computeHash(String geometry, byte[] textureData, byte[] capeData) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] geometryBytes = geometry == null ? EMPTY_BYTES : geometry.getBytes(StandardCharsets.UTF_8);
            // Include field boundaries: a PNG can contain trailing bytes, so concatenation alone is ambiguous.
            digest.update(java.nio.ByteBuffer.allocate(12).putInt(geometryBytes.length)
                .putInt(textureData == null ? 0 : textureData.length)
                .putInt(capeData == null ? 0 : capeData.length).array());
            digest.update(geometryBytes);
            if (textureData != null) digest.update(textureData);
            if (capeData != null) digest.update(capeData);
            return HEX.formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    // Skin Announce Payload (Server -> Client)
    public record SkinAnnouncePayload(UUID uuid, SkinId skinId, String hash) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SkinAnnouncePayload> ID = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("bedrockskins", "skin_announce"));
        
        public static final StreamCodec<RegistryFriendlyByteBuf, SkinAnnouncePayload> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, SkinAnnouncePayload::uuid,
            OPTIONAL_SKIN_ID_CODEC, SkinAnnouncePayload::skinId,
            HASH_CODEC, SkinAnnouncePayload::hash,
            SkinAnnouncePayload::new
        );

        public SkinAnnouncePayload {
            hash = nullToEmpty(hash);
        }

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return ID; }
    }

    // Request Skin Data Payload (Client -> Server)
    public record RequestSkinDataPayload(String hash) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RequestSkinDataPayload> ID = new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("bedrockskins", "request_skin_data"));
        
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestSkinDataPayload> CODEC = StreamCodec.composite(
            HASH_CODEC, RequestSkinDataPayload::hash,
            RequestSkinDataPayload::new
        );

        public RequestSkinDataPayload {
            hash = nullToEmpty(hash);
        }

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return ID; }
    }

    public record CosmeticData(String id, String type, String name, Set<String> zones,
                               String geometry, String slimGeometry, byte[] textureData, int tintColor, String side) {
        public CosmeticData {
            id = nullToEmpty(id);
            type = nullToEmpty(type);
            name = nullToEmpty(name);
            zones = zones == null ? Set.of() : Set.copyOf(zones);
            geometry = nullToEmpty(geometry);
            slimGeometry = slimGeometry == null || slimGeometry.isEmpty() ? geometry : slimGeometry;
            textureData = nullToEmpty(textureData);
            tintColor &= 0xFFFFFF;
            side = nullToEmpty(side);
        }
    }

    private static void writeCosmetics(RegistryFriendlyByteBuf buf, List<CosmeticData> cosmetics) {
        int count = Math.min(cosmetics.size(), 32);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            CosmeticData cosmetic = cosmetics.get(i);
            buf.writeUtf(cosmetic.id(), 128);
            buf.writeUtf(cosmetic.type(), 64);
            buf.writeUtf(cosmetic.name(), 128);
            int zoneCount = Math.min(cosmetic.zones().size(), 32);
            buf.writeVarInt(zoneCount);
            var zones = cosmetic.zones().iterator();
            for (int j = 0; j < zoneCount; j++) buf.writeUtf(zones.next(), 64);
            COMPRESSED_GEOMETRY_CODEC.encode(buf, cosmetic.geometry());
            COMPRESSED_GEOMETRY_CODEC.encode(buf, cosmetic.slimGeometry());
            buf.writeByteArray(cosmetic.textureData());
            buf.writeInt(cosmetic.tintColor());
            buf.writeUtf(cosmetic.side(), 8);
        }
    }

    private static List<CosmeticData> readCosmetics(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 32) throw new DecoderException("Invalid cosmetic count: " + size);
        List<CosmeticData> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String id = buf.readUtf(128);
            String type = buf.readUtf(64);
            String name = buf.readUtf(128);
            int zoneCount = buf.readVarInt();
            if (zoneCount < 0 || zoneCount > 32) throw new DecoderException("Invalid Persona zone count: " + zoneCount);
            java.util.LinkedHashSet<String> zones = new java.util.LinkedHashSet<>();
            for (int zoneIndex = 0; zoneIndex < zoneCount; zoneIndex++) zones.add(buf.readUtf(64));
            result.add(new CosmeticData(id, type, name, zones,
                COMPRESSED_GEOMETRY_CODEC.decode(buf), COMPRESSED_GEOMETRY_CODEC.decode(buf),
                buf.readByteArray(1_048_576), buf.readInt(), buf.readUtf(8)));
        }
        return List.copyOf(result);
    }

    private static final StreamCodec<RegistryFriendlyByteBuf, List<CosmeticData>> COSMETICS_CODEC =
        StreamCodec.of(BedrockSkinsNetworking::writeCosmetics, BedrockSkinsNetworking::readCosmetics);

    public record SetCosmeticsPayload(List<CosmeticData> cosmetics) implements CustomPacketPayload {
        public static final Type<SetCosmeticsPayload> ID = new Type<>(Identifier.fromNamespaceAndPath("bedrockskins", "set_cosmetics"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetCosmeticsPayload> CODEC = StreamCodec.composite(
            COSMETICS_CODEC, SetCosmeticsPayload::cosmetics,
            SetCosmeticsPayload::new
        );
        public SetCosmeticsPayload { cosmetics = cosmetics == null ? List.of() : List.copyOf(cosmetics); }
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    public record CosmeticsUpdatePayload(UUID uuid, List<CosmeticData> cosmetics) implements CustomPacketPayload {
        public static final Type<CosmeticsUpdatePayload> ID = new Type<>(Identifier.fromNamespaceAndPath("bedrockskins", "cosmetics_update"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CosmeticsUpdatePayload> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, CosmeticsUpdatePayload::uuid,
            COSMETICS_CODEC, CosmeticsUpdatePayload::cosmetics,
            CosmeticsUpdatePayload::new
        );
        public CosmeticsUpdatePayload { cosmetics = cosmetics == null ? List.of() : List.copyOf(cosmetics); }
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    private static final StreamCodec<ByteBuf, String> EMOTE_TEXT =
        ByteBufCodecs.stringUtf8(128).map(value -> value, BedrockSkinsNetworking::nullToEmpty);

    public record PlayEmotePayload(String id, String name, String animationName,
                                   String animation, float duration) implements CustomPacketPayload {
        public static final Type<PlayEmotePayload> ID = new Type<>(Identifier.fromNamespaceAndPath("bedrockskins", "play_emote"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlayEmotePayload> CODEC = StreamCodec.composite(
            EMOTE_TEXT, PlayEmotePayload::id,
            EMOTE_TEXT, PlayEmotePayload::name,
            EMOTE_TEXT, PlayEmotePayload::animationName,
            COMPRESSED_GEOMETRY_CODEC, PlayEmotePayload::animation,
            ByteBufCodecs.FLOAT, PlayEmotePayload::duration,
            PlayEmotePayload::new
        );
        public boolean isStop() { return STOP_EMOTE_ID.equals(id); }
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    public record EmoteUpdatePayload(UUID uuid, String id, String name, String animationName,
                                     String animation, float duration) implements CustomPacketPayload {
        public static final Type<EmoteUpdatePayload> ID = new Type<>(Identifier.fromNamespaceAndPath("bedrockskins", "emote_update"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EmoteUpdatePayload> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, EmoteUpdatePayload::uuid,
            EMOTE_TEXT, EmoteUpdatePayload::id,
            EMOTE_TEXT, EmoteUpdatePayload::name,
            EMOTE_TEXT, EmoteUpdatePayload::animationName,
            COMPRESSED_GEOMETRY_CODEC, EmoteUpdatePayload::animation,
            ByteBufCodecs.FLOAT, EmoteUpdatePayload::duration,
            EmoteUpdatePayload::new
        );
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }
}
