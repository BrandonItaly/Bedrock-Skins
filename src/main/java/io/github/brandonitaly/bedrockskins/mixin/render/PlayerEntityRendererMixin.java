package io.github.brandonitaly.bedrockskins.mixin.render;

import io.github.brandonitaly.bedrockskins.client.render.model.BedrockModelManager;
import io.github.brandonitaly.bedrockskins.client.render.state.BedrockRenderStateStore;
import io.github.brandonitaly.bedrockskins.client.appearance.skin.SkinManager;
import io.github.brandonitaly.bedrockskins.client.appearance.persona.PersonaManager;
import io.github.brandonitaly.bedrockskins.client.appearance.skin.MojangSkinManager;
import io.github.brandonitaly.bedrockskins.client.render.state.RenderPoseUtils;
import io.github.brandonitaly.bedrockskins.pack.loader.SkinPackLoader;
import io.github.brandonitaly.bedrockskins.pack.model.SkinId;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AvatarRenderer.class)
public abstract class PlayerEntityRendererMixin {

    @Unique
    private void bedrockSkins$renderArm(PoseStack matrices, int light, Identifier skinTexture, boolean sleeveVisible, ModelPart vanillaArm, SkinId skinId, ModelPart bedrockArm, ModelPart bedrockSleeve, boolean sleeveIsChild, SubmitNodeCollector queue) {
        var bedrockSkin = SkinPackLoader.getLoadedSkin(skinId);
        var texture = (bedrockSkin != null && bedrockSkin.identifier != null) ? bedrockSkin.identifier : skinTexture;

        var layer = RenderTypes.entityTranslucent(texture);

        final PartPose armPose = vanillaArm.storePose();

        queue.submitCustomGeometry(matrices, layer, (entry, consumer) -> {
            PoseStack ms = RenderPoseUtils.copyOf(entry);

            bedrockArm.resetPose();
            bedrockArm.loadPose(armPose);
            bedrockArm.visible = true;
            
            if (bedrockSleeve != null) {
                if (!sleeveIsChild) {
                    bedrockSleeve.resetPose();
                    bedrockSleeve.loadPose(armPose);
                }
                bedrockSleeve.visible = sleeveVisible;
            }

            bedrockArm.render(ms, consumer, light, OverlayTexture.NO_OVERLAY);

            if (bedrockSleeve != null && !sleeveIsChild && sleeveVisible) {
                bedrockSleeve.render(ms, consumer, light, OverlayTexture.NO_OVERLAY);
            }
        });
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void updateRenderState(Avatar player, AvatarRenderState state, float tickDelta, CallbackInfo ci) {
        if (player instanceof AbstractClientPlayer cp) {
            java.util.UUID uuid = cp.getUUID();
            BedrockRenderStateStore.setUniqueId(state, uuid);
            BedrockRenderStateStore.setSkinId(state, SkinManager.getSkin(uuid));
        }
    }

    @WrapWithCondition(
        method = "renderHand",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModelPart(Lnet/minecraft/client/model/geom/ModelPart;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IILnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"
        )
    )
    private boolean bedrockSkins$shouldSubmitArm(SubmitNodeCollector collector, ModelPart part, PoseStack poseStack,
                                                 RenderType renderType, int light, int overlay, TextureAtlasSprite sprite) {
        if (SkinManager.getLocalSelectedKey() != null) return false;
        PersonaManager.Occlusion hidden = PersonaManager.occlusion(minecraftUuid());
        HumanoidModel<?> model = ((AvatarRenderer<?>)(Object)this).getModel();
        if (part == model.rightArm) return !hidden.rightArm();
        if (part == model.leftArm) return !hidden.leftArm();
        if (model instanceof PlayerModel playerModel) {
            if (part == playerModel.rightSleeve) return !hidden.rightSleeve();
            if (part == playerModel.leftSleeve) return !hidden.leftSleeve();
        }
        return true;
    }

    @Inject(method = "renderHand", at = @At("TAIL"))
    private void bedrockSkins$renderBedrockHand(PoseStack matrices, SubmitNodeCollector queue, int light, Identifier tex, ModelPart arm, boolean sleeveVisible, CallbackInfo ci) {
        HumanoidModel<?> model = ((AvatarRenderer<?>)(Object)this).getModel();
        boolean isRightArm = (arm == model.rightArm);
        var playerId = minecraftUuid();
        PersonaManager.Occlusion hidden = PersonaManager.occlusion(playerId);
        SkinId skinId = SkinManager.getLocalSelectedKey();
        if (skinId != null) {
            var bedrockModel = BedrockModelManager.getModel(skinId);
            if (bedrockModel != null) {
                ModelPart bedrockArm = isRightArm ? bedrockModel.customRightArm : bedrockModel.customLeftArm;
                boolean armHidden = isRightArm ? hidden.rightArm() : hidden.leftArm();
                if (bedrockArm != null && !armHidden) {
                    ModelPart bedrockSleeve = null;
                    boolean sleeveIsChild = false;
                    String prefix = isRightArm ? "right" : "left";
                    if (bedrockArm.hasChild(prefix + "_sleeve")) {
                        bedrockSleeve = bedrockArm.getChild(prefix + "_sleeve");
                        sleeveIsChild = true;
                    } else if (bedrockArm.hasChild(prefix + "Sleeve")) {
                        bedrockSleeve = bedrockArm.getChild(prefix + "Sleeve");
                        sleeveIsChild = true;
                    } else {
                        bedrockSleeve = bedrockModel.partsMap.get(prefix + "_sleeve");
                        if (bedrockSleeve == null) bedrockSleeve = bedrockModel.partsMap.get(prefix + "Sleeve");
                    }
                    boolean cosmeticSleeveHidden = isRightArm ? hidden.rightSleeve() : hidden.leftSleeve();
                    bedrockSkins$renderArm(matrices, light, tex, sleeveVisible && !cosmeticSleeveHidden, arm, skinId,
                        bedrockArm, bedrockSleeve, sleeveIsChild, queue);
                }
            }
        }

        var cosmetics = PersonaManager.equipped(playerId);
        if (cosmetics.isEmpty()) return;
        var player = Minecraft.getInstance().player;
        boolean slim = MojangSkinManager.isSkinSlim(SkinPackLoader.getLoadedSkin(skinId))
            || (player != null && player.getSkin().model() == PlayerModelType.SLIM);
        for (var cosmetic : cosmetics) {
            if (!PersonaManager.rendersArm(playerId, cosmetic, isRightArm)) continue;
            var cosmeticModel = PersonaManager.model(cosmetic, slim);
            var cosmeticTexture = PersonaManager.texture(playerId, cosmetic);
            if (cosmeticModel == null || cosmeticTexture == null) continue;
            PersonaManager.prepareTexture(playerId, cosmetic);
            ModelPart cosmeticArm = isRightArm ? cosmeticModel.customRightArm : cosmeticModel.customLeftArm;
            if (cosmeticArm == null) continue;
            var cosmeticLayer = RenderTypes.entityTranslucent(cosmeticTexture);
            PartPose pose = arm.storePose();
            queue.submitCustomGeometry(matrices, cosmeticLayer, (entry, consumer) -> {
                PoseStack stack = RenderPoseUtils.copyOf(entry);
                cosmeticArm.resetPose();
                cosmeticArm.loadPose(pose);
                cosmeticArm.visible = true;
                cosmeticArm.render(stack, consumer, light, OverlayTexture.NO_OVERLAY);
            });
        }
    }

    @Unique
    private java.util.UUID minecraftUuid() {
        var player = Minecraft.getInstance().player;
        return player == null ? null : player.getUUID();
    }

    @Inject(method = "isEntityUpsideDown", at = @At("HEAD"), cancellable = true)
    private void isEntityUpsideDown(Avatar player, CallbackInfoReturnable<Boolean> ci) {
        if (!(player instanceof AbstractClientPlayer cp)) return;
        var skin = SkinPackLoader.getLoadedSkin(SkinManager.getSkin(cp.getUUID()));
        if (skin != null && skin.upsideDown) ci.setReturnValue(true);
    }

    @Inject(method = "getTextureLocation", at = @At("HEAD"), cancellable = true)
    private void getTexture(AvatarRenderState state, CallbackInfoReturnable<Identifier> ci) {
        var uuid = BedrockRenderStateStore.getUniqueId(state);
        var skin = SkinPackLoader.getLoadedSkin(SkinManager.getSkin(uuid));
        if (skin != null && skin.identifier != null) ci.setReturnValue(skin.identifier);
    }
}
