package io.github.brandonitaly.bedrockskins.client.appearance.persona;

import io.github.brandonitaly.bedrockskins.pack.model.AssetSource;
import io.github.brandonitaly.bedrockskins.pack.model.LoadedCosmetic;
import io.github.brandonitaly.bedrockskins.pack.StringUtils;
import io.github.brandonitaly.bedrockskins.pack.persona.PersonaTexturePayload;
import io.github.brandonitaly.bedrockskins.pack.persona.PersonaAnimationClock;
import io.github.brandonitaly.bedrockskins.pack.persona.BlinkAnimation;
import io.github.brandonitaly.bedrockskins.pack.persona.PersonaColors;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import io.github.brandonitaly.bedrockskins.client.render.texture.SkinTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Owns independently tinted texture variants and animation frames for Persona pieces. */
final class PersonaTextureManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<VariantKey, ManagedTexture> TEXTURES = new ConcurrentHashMap<>();

    private PersonaTextureManager() {}

    static void register(LoadedCosmetic cosmetic) {
        if (!(cosmetic.texture instanceof AssetSource.Memory)) return;
        cosmetic.textureIdentifier = textureId(cosmetic, cosmetic.defaultTintColor);
    }

    static Identifier texture(LoadedCosmetic cosmetic, int color) {
        if (cosmetic == null) return null;
        ManagedTexture variant = variant(cosmetic, color);
        return variant == null ? cosmetic.textureIdentifier : variant.id;
    }

    private static ManagedTexture variant(LoadedCosmetic cosmetic, int color) {
        if (!(cosmetic.texture instanceof AssetSource.Memory memory)) return null;
        int effectiveColor = cosmetic.tintable ? color & 0xFFFFFF : cosmetic.defaultTintColor;
        VariantKey key = new VariantKey(cosmetic.id, effectiveColor);
        ManagedTexture existing = TEXTURES.get(key);
        if (existing != null) return existing;
        return TEXTURES.computeIfAbsent(key, k -> create(cosmetic, k, memory.data()));
    }

    static void prepare(LoadedCosmetic cosmetic, int color) {
        if (cosmetic == null) return;
        ManagedTexture animation = variant(cosmetic, color);
        if (animation == null || animation.regions.isEmpty()) return;
        long now = System.nanoTime();
        long animationTick = now / 50_000_000L;
        if (animation.lastTick == animationTick) return;
        animation.lastTick = animationTick;
        NativeImage target = animation.texture.getPixels();
        if (target == null) return;
        boolean changed = false;
        long linearFrame = PersonaAnimationClock.frame(now);
        for (int i = 0; i < animation.regions.size(); i++) {
            AnimatedRegion region = animation.regions.get(i);
            int frame = region.expression == 1 ? animation.blink.frame(now, region.frameCount)
                : Math.floorMod(linearFrame, region.frameCount);
            changed |= animation.frames[i] != frame;
            animation.frames[i] = frame;
        }
        if (!changed) return;
        // Reapply every region in order so overlapping strips retain the same result.
        for (int i = 0; i < animation.regions.size(); i++) {
            AnimatedRegion region = animation.regions.get(i);
            int sourceY = animation.frames[i] * region.frameHeight;
            if (sourceY + region.frameHeight > region.tinted.getHeight()) continue;
            region.tinted.copyRect(target, 0, sourceY,
                region.x, region.y, region.width, region.frameHeight, false, false);
        }
        animation.texture.upload();
    }

    static void remove(String cosmeticId) {
        List<VariantKey> keys = TEXTURES.keySet().stream().filter(key -> key.cosmeticId.equals(cosmeticId)).toList();
        for (VariantKey key : keys) {
            ManagedTexture texture = TEXTURES.remove(key);
            if (texture != null) texture.closeAndRelease();
        }
    }

    static void clear() {
        TEXTURES.values().forEach(ManagedTexture::closeAndRelease);
        TEXTURES.clear();
    }

    private static ManagedTexture create(LoadedCosmetic cosmetic, VariantKey key, byte[] data) {
        List<AnimatedRegion> regions = new ArrayList<>();
        NativeImage atlas = null;
        SkinTexture texture = null;
        try {
            PersonaTexturePayload payload = PersonaTexturePayload.decode(data);
            atlas = readTinted(payload.baseTexture(), payload.tintMask(), payload.tintBaseColor(), key.color);
            for (var region : payload.animations()) {
                NativeImage strip = readTinted(region.textureStrip(), region.tintMaskStrip(), payload.tintBaseColor(), key.color);
                regions.add(new AnimatedRegion(region.atlasX(), region.atlasY(), region.width(),
                    region.frameHeight(), region.frameCount(), region.expression(), strip));
                if ((long) region.atlasX() + region.width() > atlas.getWidth()
                        || (long) region.atlasY() + region.frameHeight() > atlas.getHeight()
                        || region.width() > strip.getWidth()
                        || (long) region.frameHeight() * region.frameCount() > strip.getHeight()) {
                    throw new IOException("Persona animation region exceeds its texture bounds");
                }
            }

            Identifier id = textureId(cosmetic, key.color);
            texture = new SkinTexture(() -> "persona_cosmetic", atlas);
            ManagedTexture result = new ManagedTexture(id, texture, regions);
            texture.register(Minecraft.getInstance().getTextureManager(), id);
            return result;
        } catch (Exception e) {
            if (texture != null) texture.close();
            else if (atlas != null) atlas.close();
            regions.forEach(region -> region.tinted.close());
            LOGGER.warn("Failed to register Persona texture variant {} #{}", cosmetic.displayName,
                String.format("%06X", key.color), e);
            return null;
        }
    }

    // Each color owns a separate variant, so the untinted pixels and mask need not survive registration.
    private static NativeImage readTinted(byte[] data, byte[] maskData, int baseColor, int selectedColor) throws IOException {
        NativeImage image = NativeImage.read(data);
        if (maskData.length == 0) return image;
        try (NativeImage mask = NativeImage.read(maskData)) {
            int width = image.getWidth();
            int height = image.getHeight();
            if (mask.getWidth() != width || mask.getHeight() != height) return image;
            float[] base = PersonaColors.hsv(baseColor);
            float[] selected = PersonaColors.hsv(selectedColor);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int amount = (mask.getPixel(x, y) >> 16) & 0xFF;
                    if (amount != 0) image.setPixel(x, y, PersonaColors.tint(image.getPixel(x, y), amount, base, selected));
                }
            }
            return image;
        } catch (IOException | RuntimeException e) {
            image.close();
            throw e;
        }
    }

    private static Identifier textureId(LoadedCosmetic cosmetic, int color) {
        return Identifier.fromNamespaceAndPath("bedrockskins",
            "persona/" + StringUtils.sanitize(cosmetic.id) + "/" + String.format("%06x", color & 0xFFFFFF));
    }

    private record VariantKey(String cosmeticId, int color) {}

    private record AnimatedRegion(int x, int y, int width, int frameHeight, int frameCount, int expression,
                                  NativeImage tinted) {}

    private static final class ManagedTexture {
        private final Identifier id;
        private final SkinTexture texture;
        private final List<AnimatedRegion> regions;
        private final int[] frames;
        private long lastTick = Long.MIN_VALUE;
        private final BlinkAnimation blink = new BlinkAnimation();

        private ManagedTexture(Identifier id, SkinTexture texture, List<AnimatedRegion> regions) {
            this.id = id;
            this.texture = texture;
            this.regions = List.copyOf(regions);
            this.frames = new int[regions.size()];
            Arrays.fill(this.frames, -1);
        }

        private void closeAndRelease() {
            SkinTexture.release(Minecraft.getInstance().getTextureManager(), id);
            regions.forEach(region -> region.tinted.close());
        }
    }
}
