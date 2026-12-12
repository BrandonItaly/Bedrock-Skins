package io.github.brandonitaly.bedrockskins.client;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;

/** Shared HTTP client for Bedrock Skins' account and remote texture requests. */
public final class ContentManager {
    public static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private ContentManager() {}

    public static HttpRequest.Builder minecraftAccountRequest(String path, String accessToken) {
        // Launchers can supply a services proxy for the access token they give the game.
        String host = System.getProperty("minecraft.api.services.host", "https://api.minecraftservices.com");
        String base = host.endsWith("/") ? host : host + "/";
        return HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + accessToken);
    }

    public static CompletableFuture<Void> sendAccountChange(HttpRequest request, String action) {
        return HTTP_CLIENT.sendAsync(request, HttpResponse.BodyHandlers.discarding())
            .thenAccept(response -> {
                int status = response.statusCode();
                if (status == 401 || status == 403) {
                    throw new IllegalStateException("Unauthorized: Invalid or expired Minecraft session.");
                }
                if (status != 200 && status != 204) {
                    throw new IllegalStateException("Failed to " + action + ": HTTP " + status);
                }
            });
    }
}
