package com.sandevistan.client;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Остаточные образы. Пока способность включена и игрок двигается, за ним тянется
 * длинный плотный шлейф копий. Цвет зависит от «возраста» копии:
 * оранжевый -> розовый -> фиолетовый -> синий -> бледно-голубой.
 */
public final class AfterimageRenderer {
    private static final int MAX_SNAPS = 64;
    private static final int LIFE_DASH = 12;   // рывок/призрачный удар — короткий след
    private static final int LIFE_STOP = 44;   // остановка времени — длинный след (~2 c)
    private static final Map<UUID, ArrayDeque<Snap>> SNAPS = new HashMap<>();

    private static final float[][] GRADIENT = {
            {1.00f, 0.55f, 0.25f},  // оранжево-коричневый (ближе к игроку)
            {0.95f, 0.30f, 0.55f},  // розово-красный
            {0.60f, 0.30f, 0.90f},  // фиолетовый
            {0.30f, 0.50f, 1.00f},  // синий
            {0.75f, 0.92f, 1.00f}   // бледно-голубой (самый старый)
    };

    private static final class Snap {
        final double x, y, z;
        final float bodyYaw, headYaw, pitch, limbPos, limbSpeed;
        final boolean sneaking;
        final int maxAge;
        int age;

        Snap(AbstractClientPlayerEntity p, int mode) {
            this.x = p.getX(); this.y = p.getY(); this.z = p.getZ();
            this.bodyYaw = p.bodyYaw; this.headYaw = p.headYaw; this.pitch = p.getPitch();
            this.limbPos = p.limbAnimator.getPos();
            this.limbSpeed = p.limbAnimator.getSpeed();
            this.sneaking = p.isInSneakingPose();
            this.maxAge = mode >= 2 ? LIFE_STOP : LIFE_DASH;
        }
    }

    private AfterimageRenderer() {}

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(AfterimageRenderer::render);
    }

    public static void tick(MinecraftClient mc) {
        if (mc.world == null) {
            SNAPS.clear();
            return;
        }
        for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
            ArrayDeque<Snap> q = SNAPS.computeIfAbsent(p.getUuid(), k -> new ArrayDeque<>());
            for (Snap s : q) s.age++;
            q.removeIf(s -> s.age > s.maxAge);

            Integer mode = ClientState.ACTIVE.get(p.getUuid());
            if (mode == null || mode <= 0) continue;

            // новая копия каждый тик, но только если игрок сдвинулся (иначе копии слипаются в одну точку)
            Snap last = q.peekLast();
            boolean moved = last == null;
            if (!moved) {
                double dx = p.getX() - last.x, dy = p.getY() - last.y, dz = p.getZ() - last.z;
                moved = dx * dx + dy * dy + dz * dz > 0.0016
                        || Math.abs(MathHelper.wrapDegrees(p.bodyYaw - last.bodyYaw)) > 4f;
            }
            if (moved) {
                q.addLast(new Snap(p, mode));
                while (q.size() > MAX_SNAPS) q.pollFirst();
            }
        }
    }

    private static float[] gradient(float f) {
        float x = MathHelper.clamp(f, 0f, 1f) * (GRADIENT.length - 1);
        int i = Math.min(GRADIENT.length - 2, (int) x);
        float t = x - i;
        return new float[]{
                MathHelper.lerp(t, GRADIENT[i][0], GRADIENT[i + 1][0]),
                MathHelper.lerp(t, GRADIENT[i][1], GRADIENT[i + 1][1]),
                MathHelper.lerp(t, GRADIENT[i][2], GRADIENT[i + 1][2])
        };
    }

    private static void render(WorldRenderContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || SNAPS.isEmpty()) return;
        VertexConsumerProvider consumers = ctx.consumers();
        if (consumers == null) return;
        Vec3d cam = ctx.camera().getPos();
        MatrixStack m = ctx.matrixStack();

        for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
            ArrayDeque<Snap> q = SNAPS.get(p.getUuid());
            if (q == null || q.isEmpty()) continue;
            EntityRenderer<?> r0 = mc.getEntityRenderDispatcher().getRenderer(p);
            if (!(r0 instanceof PlayerEntityRenderer pr)) continue;
            PlayerEntityModel<AbstractClientPlayerEntity> model = pr.getModel();
            RenderLayer layer = RenderLayer.getEntityTranslucent(p.getSkinTexture());
            VertexConsumer vc = consumers.getBuffer(layer);

            for (Snap s : q) {
                double dx = s.x - cam.x, dy = s.y - cam.y, dz = s.z - cam.z;
                double cy = dy + 0.9;
                if (dx * dx + cy * cy + dz * dz < 1.44) continue; // слишком близко к камере

                model.handSwingProgress = 0f;
                model.riding = false;
                model.child = false;
                model.sneaking = s.sneaking;
                model.leaningPitch = 0f;
                ClientAnim.suppress = true; // у копий — обычная поза, без анимации способностей
                try {
                    model.setAngles(p, s.limbPos, s.limbSpeed, p.age, MathHelper.wrapDegrees(s.headYaw - s.bodyYaw), s.pitch);
                } finally {
                    ClientAnim.suppress = false;
                }

                m.push();
                m.translate(dx, dy, dz);
                m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f - s.bodyYaw));
                m.scale(-1f, -1f, 1f);
                m.scale(0.9375f, 0.9375f, 0.9375f);
                m.translate(0f, -1.501f, 0f);

                float f = s.age / (float) s.maxAge;
                float[] c = gradient(f);
                float a = 0.62f * Math.min(1f, (1f - f) / 0.18f);
                model.render(m, vc, 0xF000F0, OverlayTexture.DEFAULT_UV, c[0], c[1], c[2], a);
                m.pop();
            }
            if (consumers instanceof VertexConsumerProvider.Immediate imm) imm.draw(layer);
        }
    }
}
