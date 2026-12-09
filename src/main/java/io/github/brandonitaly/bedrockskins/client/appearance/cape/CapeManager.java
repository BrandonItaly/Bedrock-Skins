package io.github.brandonitaly.bedrockskins.client.appearance.cape;

import io.github.brandonitaly.bedrockskins.client.ContentManager;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import io.github.brandonitaly.bedrockskins.client.appearance.skin.AccountProfileRefresh;
import net.minecraft.client.Minecraft;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import org.slf4j.Logger;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public final class CapeManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new Gson();
    private static final java.util.Set<String> downloadingCapes = ConcurrentHashMap.newKeySet();
    private static final ConcurrentHashMap<Identifier, ClientAsset.Texture> registeredCapes = new ConcurrentHashMap<>();

    public static boolean isAccountCapeTexture(Identifier id) {
        return id.getNamespace().equals("bedrockskins") && id.getPath().startsWith("capes/mojang/");
    }

    public static ClientAsset.Texture getRegisteredCape(Identifier id) {
        return registeredCapes.get(id);
    }

    public static class MinecraftCape {
        public final String id;
        public final String state;
        public final String url;
        public final String alias;
        public final Identifier textureIdentifier;

        public MinecraftCape(String id, String state, String url, String alias) {
            this(id, state, url, alias, Identifier.fromNamespaceAndPath("bedrockskins",
                "capes/mojang/" + id.toLowerCase().replace("-", "_").replace(" ", "_")));
        }

        public MinecraftCape(String id, String state, String url, String alias, Identifier textureIdentifier) {
            this.id = id;
            this.state = state;
            this.url = url;
            this.alias = alias;
            this.textureIdentifier = textureIdentifier;
        }
    }

    private CapeManager() {}

    public static CompletableFuture<List<MinecraftCape>> fetchOwnedCapes(String accessToken) {
        HttpRequest request = ContentManager.minecraftAccountRequest("minecraft/profile", accessToken)
                .GET()
                .build();
        return ContentManager.HTTP_CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() == 401 || response.statusCode() == 403) {
                        throw new RuntimeException("Unauthorized: Invalid or expired Minecraft session.");
                    }
                    if (response.statusCode() != 200) {
                        throw new RuntimeException("Failed to fetch profile: HTTP " + response.statusCode());
                    }
                    List<MinecraftCape> capes = new ArrayList<>();
                    JsonObject json = GSON.fromJson(response.body(), JsonObject.class);
                    if (json.has("capes")) {
                        JsonArray capesArray = json.getAsJsonArray("capes");
                        for (JsonElement element : capesArray) {
                            JsonObject capeObj = element.getAsJsonObject();
                            String id = capeObj.get("id").getAsString();
                            String state = capeObj.get("state").getAsString();
                            String url = capeObj.get("url").getAsString();
                            String alias = capeObj.has("alias") ? capeObj.get("alias").getAsString() : id;
                            capes.add(new MinecraftCape(id, state, url, alias));
                        }
                    }
                    return capes;
                });
    }

    public static CompletableFuture<Void> equipCape(String accessToken, String capeId) {
        String jsonBody = "{\"capeId\":\"" + capeId + "\"}";
        HttpRequest request = ContentManager.minecraftAccountRequest("minecraft/profile/capes/active", accessToken)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();
        return ContentManager.HTTP_CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenAccept(response -> {
                    if (response.statusCode() != 200 && response.statusCode() != 204) {
                        throw new RuntimeException("Failed to equip cape: HTTP " + response.statusCode());
                    }
                });
    }

    public static CompletableFuture<Void> unequipCape(String accessToken) {
        HttpRequest request = ContentManager.minecraftAccountRequest("minecraft/profile/capes/active", accessToken)
                .DELETE()
                .build();
        return ContentManager.HTTP_CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenAccept(response -> {
                    if (response.statusCode() != 200 && response.statusCode() != 204) {
                        throw new RuntimeException("Failed to unequip cape: HTTP " + response.statusCode());
                    }
                });
    }

    public static void downloadAndRegisterCape(MinecraftCape cape, Runnable onLoad) {
        if (cape.url == null || cape.url.isBlank()) {
            return;
        }

        Identifier texIdx = cape.textureIdentifier;

        if (registeredCapes.containsKey(texIdx) || !downloadingCapes.add(cape.id)) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        var user = minecraft.getUser();
        JsonObject texture = new JsonObject();
        texture.addProperty("url", cape.url);
        JsonObject textures = new JsonObject();
        textures.add("CAPE", texture);
        var profile = AccountProfileRefresh.localTextureProfile(user.getProfileId(), user.getName(), textures);
        minecraft.getSkinManager().get(profile).whenCompleteAsync((skin, error) -> {
            downloadingCapes.remove(cape.id);
            if (error != null) {
                LOGGER.warn("Failed to load cape {}", cape.id, error);
                return;
            }
            skin.map(PlayerSkin::cape).ifPresent(loadedCape -> {
                registeredCapes.put(texIdx, loadedCape);
                if (onLoad != null) onLoad.run();
            });
        }, minecraft);
    }
}
