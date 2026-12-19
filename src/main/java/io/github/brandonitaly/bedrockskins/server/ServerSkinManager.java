package io.github.brandonitaly.bedrockskins.server;

import io.github.brandonitaly.bedrockskins.network.BedrockSkinsNetworking;
import io.github.brandonitaly.bedrockskins.pack.model.SkinId;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

public final class ServerSkinManager {
    private ServerSkinManager() {}

    public record ActiveSkin(SkinId skinId, String hash) {}

    private static final Map<String, PlayerSkinData> skinRegistry = new HashMap<>();
    private static final Map<UUID, ActiveSkin> playerActiveSkins = new HashMap<>();

    public static synchronized String setSkin(UUID uuid, SkinId skinId, String geometry, byte[] textureData, byte[] capeData) {
        if (uuid == null) return null;
        if (skinId == null) {
            removeSkin(uuid);
            return null;
        }

        String hash = BedrockSkinsNetworking.computeHash(geometry, textureData, capeData);

        skinRegistry.computeIfAbsent(hash, h -> new PlayerSkinData(skinId, geometry, textureData, capeData));
        ActiveSkin previous = playerActiveSkins.put(uuid, new ActiveSkin(skinId, hash));
        if (previous != null && !hash.equals(previous.hash())) releaseIfUnused(previous);
        return hash;
    }

    public static synchronized PlayerSkinData getSkinData(String hash) {
        return hash == null ? null : skinRegistry.get(hash);
    }

    public static synchronized void removeSkin(UUID uuid) {
        ActiveSkin previous = playerActiveSkins.remove(uuid);
        if (previous != null) releaseIfUnused(previous);
    }

    private static void releaseIfUnused(ActiveSkin skin) {
        if (getAnyActivePlayerWithHash(skin.hash()) == null) skinRegistry.remove(skin.hash());
    }

    public static synchronized Map<UUID, ActiveSkin> getAllActiveSkins() {
        return Map.copyOf(playerActiveSkins);
    }

    public static synchronized UUID getAnyActivePlayerWithHash(String hash) {
        if (hash == null) return null;
        for (Map.Entry<UUID, ActiveSkin> entry : playerActiveSkins.entrySet()) {
            if (hash.equals(entry.getValue().hash())) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static synchronized void cleanUnusedSkins() {
        var activeHashes = new HashSet<String>();
        for (ActiveSkin skin : playerActiveSkins.values()) activeHashes.add(skin.hash());
        skinRegistry.keySet().retainAll(activeHashes);
    }

    public static synchronized void clear() {
        playerActiveSkins.clear();
        skinRegistry.clear();
    }
}
