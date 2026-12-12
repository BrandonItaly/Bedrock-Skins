package io.github.brandonitaly.bedrockskins.client.appearance.skin;

import io.github.brandonitaly.bedrockskins.client.ContentManager;
import io.github.brandonitaly.bedrockskins.pack.model.LoadedSkin;

import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class MojangSkinManager {
    private MojangSkinManager() {}

    public static boolean isSkinSlim(LoadedSkin skin) {
        return skin != null && skin.geometryData != null
            && skin.geometryData.toString().toLowerCase(Locale.ROOT).contains("slim");
    }

    public static CompletableFuture<Void> uploadSkin(String accessToken, byte[] textureBytes, String variant) {
        if (textureBytes == null || textureBytes.length == 0) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Skin texture data is empty."));
        }

        String boundary = "----BedrockSkinsBoundary" + UUID.randomUUID().toString().replace("-", "");
        String header = "--" + boundary + "\r\n"
            + "Content-Disposition: form-data; name=\"variant\"\r\n\r\n" + variant + "\r\n"
            + "--" + boundary + "\r\n"
            + "Content-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n"
            + "Content-Type: image/png\r\n\r\n";
        var body = BodyPublishers.concat(
            BodyPublishers.ofString(header),
            BodyPublishers.ofByteArray(textureBytes.clone()),
            BodyPublishers.ofString("\r\n--" + boundary + "--\r\n")
        );

        HttpRequest request = ContentManager.minecraftAccountRequest("minecraft/profile/skins", accessToken)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(body)
                .build();

        return ContentManager.sendAccountChange(request, "upload skin");
    }

    public static CompletableFuture<Void> resetSkin(String accessToken) {
        HttpRequest request = ContentManager.minecraftAccountRequest("minecraft/profile/skins/active", accessToken)
                .DELETE()
                .build();

        return ContentManager.sendAccountChange(request, "reset skin");
    }
}
