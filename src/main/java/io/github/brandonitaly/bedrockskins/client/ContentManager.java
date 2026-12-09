package io.github.brandonitaly.bedrockskins.client;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;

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
}
