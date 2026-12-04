package com.sandevistan.client;

import net.minecraft.client.model.*;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

/** 3D-модель Сандевистана: сегментированный позвоночник с рёбрами-«крыльями» на спине. */
public class SpineModel extends Model {
    public static final EntityModelLayer LAYER = new EntityModelLayer(new Identifier("sandevistan", "spine"), "main");
    public static final Identifier TEXTURE = new Identifier("sandevistan", "textures/entity/spine.png");

    private final ModelPart metal;
    private final ModelPart glow;

    public SpineModel(ModelPart root) {
        super(RenderLayer::getEntityCutoutNoCull);
        this.metal = root.getChild("metal");
        this.glow = root.getChild("glow");
    }

    public static TexturedModelData createModelData() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();

        // --- металлический корпус (uv 0,0) ---
        ModelPartBuilder mb = ModelPartBuilder.create().uv(0, 0);
        mb.cuboid(-0.5f, 0f, 2.0f, 1f, 12f, 0.9f); // стержень
        for (int i = 0; i < 8; i++) {              // позвонки
            mb.cuboid(-1.5f, 0.4f + i * 1.4f, 2.0f, 3f, 1.1f, 1.3f);
        }
        ModelPartData metal = root.addChild("metal", mb, ModelTransform.NONE);

        // --- светящиеся элементы (uv 0,16) ---
        ModelPartBuilder gb = ModelPartBuilder.create().uv(0, 16);
        for (int i = 0; i < 8; i++) {
            gb.cuboid(-0.9f, 0.7f + i * 1.4f, 3.3f, 1.8f, 0.5f, 0.2f);
        }
        ModelPartData glow = root.addChild("glow", gb, ModelTransform.NONE);

        // --- рёбра-«крылья»: 3 пары, укорачиваются вниз ---
        float[] ys = {2.0f, 5.0f, 8.0f};
        float[] len = {5.0f, 4.0f, 3.0f};
        for (int i = 0; i < 3; i++) {
            float y = ys[i], l = len[i];
            metal.addChild("wl" + i, ModelPartBuilder.create().uv(0, 0).cuboid(0f, -0.25f, 0f, l, 0.5f, 0.6f),
                    ModelTransform.of(1.2f, y, 2.6f, 0f, 0f, -0.5f));
            metal.addChild("wr" + i, ModelPartBuilder.create().uv(0, 0).cuboid(-l, -0.25f, 0f, l, 0.5f, 0.6f),
                    ModelTransform.of(-1.2f, y, 2.6f, 0f, 0f, 0.5f));
            glow.addChild("gl" + i, ModelPartBuilder.create().uv(0, 16).cuboid(l - 1.2f, -0.3f, -0.05f, 1.0f, 0.6f, 0.7f),
                    ModelTransform.of(1.2f, y, 2.6f, 0f, 0f, -0.5f));
            glow.addChild("gr" + i, ModelPartBuilder.create().uv(0, 16).cuboid(-l + 0.2f, -0.3f, -0.05f, 1.0f, 0.6f, 0.7f),
                    ModelTransform.of(-1.2f, y, 2.6f, 0f, 0f, 0.5f));
        }
        return TexturedModelData.of(data, 32, 32);
    }

    public void renderMetal(MatrixStack matrices, VertexConsumer vc, int light, int overlay) {
        metal.render(matrices, vc, light, overlay, 1f, 1f, 1f, 1f);
    }

    public void renderGlow(MatrixStack matrices, VertexConsumer vc, int light, int overlay, float r, float g, float b) {
        glow.render(matrices, vc, light, overlay, r, g, b, 1f);
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumer vertices, int light, int overlay,
                       float red, float green, float blue, float alpha) {
        metal.render(matrices, vertices, light, overlay, red, green, blue, alpha);
        glow.render(matrices, vertices, light, overlay, red, green, blue, alpha);
    }
}
