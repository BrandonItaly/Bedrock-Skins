package io.github.brandonitaly.bedrockskins.client.persistence;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class JsonCodecFileStore {
    private JsonCodecFileStore() {}

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static <T> T read(Path path, Codec<T> codec, T defaults, String name) {
        if (!Files.exists(path)) return defaults;

        try (Reader reader = Files.newBufferedReader(path)) {
            return codec.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader))
                .resultOrPartial(msg -> LOGGER.warn("{}: decode warning: {}", name, msg))
                .orElse(defaults);
        } catch (Exception e) {
            LOGGER.error("{}: failed to load", name, e);
            return defaults;
        }
    }

    public static <T> void write(Path path, Codec<T> codec, T value, String name) {
        Path tmp = null;
        try {
            JsonElement element = codec.encodeStart(JsonOps.INSTANCE, value).getOrThrow();
            Path directory = path.toAbsolutePath().getParent();
            Files.createDirectories(directory);
            tmp = Files.createTempFile(directory, path.getFileName() + ".", ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                GSON.toJson(element, writer);
            }
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            LOGGER.error("{}: failed to save", name, e);
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException cleanup) {
                    LOGGER.warn("Failed to remove temporary file {}", tmp, cleanup);
                }
            }
        }
    }
}
