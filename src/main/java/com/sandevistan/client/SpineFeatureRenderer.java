package com.sandevistan.client;

import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.EntityModelLoader;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EquipmentSlot;

/** Рисует Сандевистан на спине игрока, у которого установлен имплант. */
public class SpineFeatureRenderer extends FeatureRenderer<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>> {
    private final SpineModel model;

    public SpineFeatureRenderer(FeatureRendererContext<AbstractClientPlayerEntity, PlayerEntityModel<AbstractClientPlayerEntity>> context,
                                EntityModelLoader loader) {
        super(context);
        this.model = new SpineModel(loader.getModelPart(SpineModel.LAYER));
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider vcp, int light, AbstractClientPlayerEntity player,
                       float limbAngle, float limbDistance, float tickDelta, float animationProgress,
                       float headYaw, float headPitch) {
        if (!ClientState.IMPLANTED.contains(player.getUuid()) || player.isInvisible() || player.isSpectator()) return;

        matrices.push();
        getContextModel().body.rotate(matrices); // двигаемся вместе с торсом (наклон при приседе и т.д.)
        if (!player.getEquippedStack(EquipmentSlot.CHEST).isEmpty()) {
            matrices.translate(0f, 0f, 1f / 16f); // обходим нагрудник
        }

        VertexConsumer metal = vcp.getBuffer(RenderLayer.getEntityCutoutNoCull(SpineModel.TEXTURE));
        model.renderMetal(matrices, metal, light, OverlayTexture.DEFAULT_UV);

        int mode = ClientState.ACTIVE.getOrDefault(player.getUuid(), 0);
        float pulse = 0.75f + 0.25f * (float) Math.sin(animationProgress * 0.25f);
        float r, g, b;
        switch (mode) {
            case 3 -> { r = 1f; g = 0.25f; b = 0.35f; pulse = 1f; }
            case 2 -> { r = 1f; g = 0.95f; b = 0.45f; pulse = 1f; }
            case 1 -> { r = 1f; g = 0.85f; b = 0.2f; pulse = 1f; }
            default -> { r = 0.9f; g = 0.65f; b = 0.1f; pulse *= 0.55f; }
        }
        VertexConsumer glow = vcp.getBuffer(RenderLayer.getEyes(SpineModel.TEXTURE));
        model.renderGlow(matrices, glow, 0xF000F0, OverlayTexture.DEFAULT_UV, r * pulse, g * pulse, b * pulse);
        matrices.pop();
    }
}
