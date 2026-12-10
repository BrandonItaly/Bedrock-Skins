package io.github.brandonitaly.bedrockskins.gui.screen;

import io.github.brandonitaly.bedrockskins.client.integration.NativeFileDialog;
import io.github.brandonitaly.bedrockskins.pack.editor.WritableSkinPack;

import io.github.brandonitaly.bedrockskins.gui.preview.*;
import io.github.brandonitaly.bedrockskins.gui.widget.*;

import io.github.brandonitaly.bedrockskins.client.ContentManager;
import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public class ImportSkinChoiceScreen extends SkinDialogScreen {
    private static final Logger LOGGER = LogUtils.getLogger();

    private EditBox usernameBox;
    private String usernameValue = "";
    private Button importBtn;
    private Button selectFileBtn;
    
    private boolean loading = false;
    private String statusMessage = "";
    private int statusColor = 0xFFA0A0A0;

    public ImportSkinChoiceScreen(SkinSelectionScreen parent) {
        super(parent, Component.translatable("bedrockskins.gui.import_skin.choice_title"), 208, 116);
    }

    @Override
    protected void init() {
        try {
            // Built-in packs are resources, so create their writable overlay before opening
            // either import route. Custom packs already have this directory and are unchanged.
            WritableSkinPack.ensure(MinecraftAccountSkin.PACK_ID);
        } catch (IOException exception) {
            loading = true;
            statusMessage = "Unable to prepare the Imports pack.";
            statusColor = 0xFFFF5555;
            LOGGER.error("Failed to prepare writable skin pack {}", MinecraftAccountSkin.PACK_ID, exception);
        }

        int y = contentTopY();

        // Button: Select File
        this.selectFileBtn = Button.builder(Component.translatable("bedrockskins.gui.import_skin.select_file"), b -> importFromFile())
                .bounds(contentLeft(), y, contentWidth(), ELEMENT_HEIGHT).build();
        this.addRenderableWidget(this.selectFileBtn);

        // Move layout cursor past Select File button and the status text space
        y = nextY(y) + 14;

        // EditBox: Username
        this.usernameBox = new EditBox(this.font, contentLeft(), y, contentWidth(), ELEMENT_HEIGHT, Component.translatable("bedrockskins.gui.import_skin.username"));
        this.usernameBox.setMaxLength(16);
        this.usernameBox.setHint(Component.translatable("bedrockskins.gui.import_skin.username.hint"));
        if (!usernameValue.isEmpty()) {
            this.usernameBox.setValue(usernameValue);
        }
        this.addRenderableWidget(this.usernameBox);

        y = nextY(y);

        // Bottom buttons: Cancel and Import
        int buttonWidth = splitButtonWidth();

        this.addRenderableWidget(Button.builder(Component.translatable("bedrockskins.button.cancel"), b -> this.onClose())
                .bounds(contentLeft(), y, buttonWidth, ELEMENT_HEIGHT).build());

        this.importBtn = Button.builder(Component.translatable("bedrockskins.button.import"), b -> importFromUsername())
                .bounds(splitButtonRightX(), y, buttonWidth, ELEMENT_HEIGHT).build();
        this.addRenderableWidget(this.importBtn);
        
        updateWidgetStates();
    }

    @Override
    public void tick() {
        super.tick();
        if (this.usernameBox != null) {
            boolean hasUsername = !this.usernameBox.getValue().trim().isEmpty();
            if (this.importBtn != null) {
                this.importBtn.active = hasUsername && !loading;
            }
        }
    }

    private void updateWidgetStates() {
        if (this.selectFileBtn != null) this.selectFileBtn.active = !loading;
        if (this.usernameBox != null) this.usernameBox.setEditable(!loading);
        if (this.importBtn != null) {
            this.importBtn.active = !loading && this.usernameBox != null && !this.usernameBox.getValue().trim().isEmpty();
        }
    }

    private void importFromFile() {
        NativeFileDialog.open("Select Skin Texture", "*.png", "PNG files", path ->
            this.minecraft.gui.setScreen(new AddSkinScreen((SkinSelectionScreen) parent, MinecraftAccountSkin.PACK_ID, path)));
    }

    private void importFromUsername() {
        if (this.usernameBox == null) return;
        String username = this.usernameBox.getValue().trim();
        if (username.isEmpty()) return;

        this.loading = true;
        this.statusMessage = "Resolving " + username + "...";
        this.statusColor = 0xFFE0E0E0;
        updateWidgetStates();

        CompletableFuture.runAsync(() -> {
            Path tempSkin = null;
            Path tempCape = null;
            try {
                HttpClient client = ContentManager.HTTP_CLIENT;

                var services = minecraft.services();
                var profile = services.profileResolver().fetchByName(username)
                    .orElseThrow(() -> new IOException("Player not found!"));
                String resolvedName = profile.name();
                var textures = services.sessionService().getTextures(profile);
                var skin = textures.skin();
                if (skin == null) throw new IOException("No skin texture found!");
                boolean isSlim = "slim".equals(skin.getMetadata("model"));

                updateStatus("Downloading skin texture...", 0xFFE0E0E0);
                tempSkin = downloadToTempFile(client, skin.getUrl(), ".png");

                var cape = textures.cape();
                if (cape != null) {
                    updateStatus("Downloading cape texture...", 0xFFE0E0E0);
                    try {
                        tempCape = downloadToTempFile(client, cape.getUrl(), ".png");
                    } catch (Exception e) {
                        LOGGER.warn("Failed to download cape for " + resolvedName, e);
                    }
                }

                // Transition to AddSkinScreen
                final Path finalTempSkin = tempSkin;
                final Path finalTempCape = tempCape;
                minecraft.execute(() -> {
                    this.minecraft.gui.setScreen(new AddSkinScreen(
                            (SkinSelectionScreen) parent,
                            MinecraftAccountSkin.PACK_ID,
                            finalTempSkin.toAbsolutePath().toString(),
                            finalTempCape != null ? finalTempCape.toAbsolutePath().toString() : null,
                            resolvedName,
                            isSlim,
                            true
                    ));
                });

            } catch (Exception e) {
                LOGGER.error("Failed to import skin from username", e);
                if (tempSkin != null) {
                    try { Files.deleteIfExists(tempSkin); } catch (IOException ignored) {}
                }
                if (tempCape != null) {
                    try { Files.deleteIfExists(tempCape); } catch (IOException ignored) {}
                }
                minecraft.execute(() -> {
                    this.loading = false;
                    this.statusMessage = e.getMessage();
                    this.statusColor = 0xFFFF5555;
                    updateWidgetStates();
                });
            }
        });
    }

    private void updateStatus(String message, int color) {
        minecraft.execute(() -> {
            this.statusMessage = message;
            this.statusColor = color;
        });
    }

    private Path downloadToTempFile(HttpClient client, String url, String extension) throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url)).GET().build();
        Path temp = Files.createTempFile("bedrock_skins_temp_", extension);
        HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(temp));
        if (response.statusCode() != 200) {
            Files.deleteIfExists(temp);
            throw new IOException("Failed to download texture: HTTP " + response.statusCode());
        }
        return temp;
    }

    @Override
    //? if >=26.4 {
    /*public void extractRenderState(GuiGraphicsExtractor gui) {
        int mouseX = gui.mouseX();
        int mouseY = gui.mouseY();
        float delta = gui.partialTicks();
    *///?} else {
    public void extractRenderState(GuiGraphicsExtractor gui, int mouseX, int mouseY, float delta) {
    //?}
        //? if >=26.4 {
        /*super.extractRenderState(gui);
        *///?} else {
        super.extractRenderState(gui, mouseX, mouseY, delta);
        //?}
        Component text;
        int color;
        if (!statusMessage.isEmpty()) {
            text = Component.literal(statusMessage);
            color = statusColor;
        } else {
            text = Component.translatable("bedrockskins.gui.import_skin.username.default_status");
            color = 0xFFA0A0A0;
        }
        int textY = popupY() + 56;
        gui.centeredText(this.font, text, popupX() + (popupWidth() / 2), textY, color);
    }

    @Override
    protected void captureDialogState() {
        if (usernameBox != null) {
            usernameValue = usernameBox.getValue();
        }
    }

    @Override
    protected void restoreDialogState() {
        if (usernameBox != null) {
            usernameBox.setValue(usernameValue);
        }
    }
}
