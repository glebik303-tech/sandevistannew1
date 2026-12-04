package com.sandevistan.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Анимации тела игрока при применении способностей. Позы накладываются поверх обычной анимации модели
 * (см. PlayerEntityModelMixin). id: 0 остановка времени, 1 рывок, 2 удар клинком, 3 барьер, 4 ультимейт, 5 выключение ульта.
 */
public final class ClientAnim {
    public static final int[] DURATION = {16, 12, 14, 16, 26, 14};
    /** uuid -> {id анимации, возраст игрока (p.age) в момент старта} */
    private static final Map<UUID, int[]> ANIMS = new ConcurrentHashMap<>();
    /** true — не накладывать анимацию (когда рисуются остаточные образы). */
    public static boolean suppress;

    private ClientAnim() {}

    public static void start(UUID uuid, int id) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || id < 0 || id >= DURATION.length) return;
        PlayerEntity p = mc.world.getPlayerByUuid(uuid);
        if (p == null) return;
        ANIMS.put(uuid, new int[]{id, p.age});
    }

    private static float L(float w, float a, float b) {
        return a + (b - a) * w;
    }

    private static float smooth(float x) {
        x = MathHelper.clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    /** Подъём до a, удержание до b, спад до конца. */
    private static float env(float p, float a, float b) {
        if (p < a) return smooth(p / a);
        if (p < b) return 1f;
        return smooth((1f - p) / (1f - b));
    }

    /** Наклон корпуса вперёд, как в приседе, но глубже (чтобы тело не «ломалось» в поясе). */
    private static void lean(PlayerEntityModel<?> m, float w, float pitch) {
        m.body.pitch = L(w, m.body.pitch, pitch);
        m.body.pivotY += 3.2f * w;
        m.head.pivotY += 4.2f * w;
        m.rightArm.pivotY += 3.2f * w;
        m.leftArm.pivotY += 3.2f * w;
        m.rightLeg.pivotZ += 3.9f * w;
        m.leftLeg.pivotZ += 3.9f * w;
        m.rightLeg.pivotY += 0.2f * w;
        m.leftLeg.pivotY += 0.2f * w;
    }

    public static void apply(PlayerEntityModel<?> m, UUID uuid, float anim) {
        int[] a = ANIMS.get(uuid);
        if (a == null) return;
        int id = a[0];
        float t = anim - a[1];
        float dur = DURATION[id];
        if (t < 0f) return;
        if (t > dur) {
            ANIMS.remove(uuid);
            return;
        }
        float p = t / dur;

        switch (id) {
            case 0 -> { // остановка времени: правая рука вперёд ладонью, левая прижата к груди
                float w = env(p, 0.25f, 0.75f);
                m.rightArm.pitch = L(w, m.rightArm.pitch, -1.55f);
                m.rightArm.yaw = L(w, m.rightArm.yaw, -0.25f);
                m.rightArm.roll += MathHelper.sin(t * 2.2f) * 0.08f * w;
                m.leftArm.pitch = L(w, m.leftArm.pitch, -0.7f);
                m.leftArm.yaw = L(w, m.leftArm.yaw, 0.9f);
                m.body.pitch = L(w, m.body.pitch, -0.12f);
                m.head.pitch = L(w, m.head.pitch, m.head.pitch - 0.1f);
            }
            case 1 -> { // рывок: корпус вперёд, руки назад, широкий шаг
                float w = env(p, 0.2f, 0.8f);
                lean(m, w, 0.5f);
                m.rightArm.pitch = L(w, m.rightArm.pitch, 1.5f);
                m.leftArm.pitch = L(w, m.leftArm.pitch, 1.5f);
                m.rightArm.roll = L(w, m.rightArm.roll, 0.2f);
                m.leftArm.roll = L(w, m.leftArm.roll, -0.2f);
                m.rightLeg.pitch = L(w, m.rightLeg.pitch, -1.0f);
                m.leftLeg.pitch = L(w, m.leftLeg.pitch, 0.9f);
                m.head.pitch = L(w, m.head.pitch, -0.2f);
            }
            case 2 -> { // удар клинком: замах назад-вверх, быстрый рубящий удар вниз, возврат
                float armPitch;
                float armYaw;
                float twist;
                float w = 1f;
                if (p < 0.35f) {
                    float k = smooth(p / 0.35f);
                    armPitch = L(k, m.rightArm.pitch, -2.7f);
                    armYaw = L(k, m.rightArm.yaw, -0.2f);
                    twist = L(k, 0f, 0.5f);
                } else if (p < 0.6f) {
                    float k = smooth((p - 0.35f) / 0.25f);
                    armPitch = L(k, -2.7f, -0.3f);
                    armYaw = L(k, -0.2f, 0.5f);
                    twist = L(k, 0.5f, -0.5f);
                } else {
                    float k = smooth((p - 0.6f) / 0.4f);
                    armPitch = L(k, -0.3f, m.rightArm.pitch);
                    armYaw = L(k, 0.5f, m.rightArm.yaw);
                    twist = L(k, -0.5f, 0f);
                    w = 1f - k;
                }
                m.rightArm.pitch = armPitch;
                m.rightArm.yaw = armYaw + twist * 0.6f;
                m.body.yaw = twist * 0.6f;
                m.leftArm.pitch = L(w, m.leftArm.pitch, -0.9f);
                m.leftArm.yaw += twist * 0.6f;
                m.rightLeg.pitch = L(w, m.rightLeg.pitch, -0.5f);
            }
            case 3 -> { // барьер: руки скрещены перед собой, лёгкая дрожь
                float w = env(p, 0.2f, 0.8f);
                float shake = MathHelper.sin(t * 3f) * 0.05f * w;
                m.rightArm.pitch = L(w, m.rightArm.pitch, -1.2f) + shake;
                m.rightArm.yaw = L(w, m.rightArm.yaw, -0.8f);
                m.leftArm.pitch = L(w, m.leftArm.pitch, -1.2f) - shake;
                m.leftArm.yaw = L(w, m.leftArm.yaw, 0.8f);
                m.head.pitch = L(w, m.head.pitch, 0.1f);
            }
            case 4 -> { // ультимейт: руки вверх, голова назад, дрожь, потом удар вниз
                float armPitch;
                float headPitch;
                float w = 1f;
                float shake = 0f;
                if (p < 0.3f) {
                    float k = smooth(p / 0.3f);
                    armPitch = L(k, m.rightArm.pitch, -3.1f);
                    headPitch = L(k, m.head.pitch, -0.6f);
                } else if (p < 0.65f) {
                    armPitch = -3.1f;
                    headPitch = -0.6f;
                    shake = MathHelper.sin(t * 1.8f) * 0.15f;
                } else if (p < 0.8f) {
                    float k = smooth((p - 0.65f) / 0.15f);
                    armPitch = L(k, -3.1f, 0.3f);
                    headPitch = L(k, -0.6f, 0.5f);
                    lean(m, k, 0.5f);
                } else {
                    float k = smooth((p - 0.8f) / 0.2f);
                    armPitch = L(k, 0.3f, m.rightArm.pitch);
                    headPitch = L(k, 0.5f, m.head.pitch);
                    w = 1f - k;
                    lean(m, w, 0.5f);
                }
                m.rightArm.pitch = armPitch;
                m.leftArm.pitch = armPitch;
                m.rightArm.roll += shake;
                m.leftArm.roll -= shake;
                m.head.pitch = headPitch;
                m.body.yaw += shake * 0.5f;
            }
            default -> { // выключение ульта: выдох, руки опускаются
                float w = env(p, 0.3f, 0.7f);
                m.rightArm.pitch = L(w, m.rightArm.pitch, 0.4f);
                m.leftArm.pitch = L(w, m.leftArm.pitch, 0.4f);
                m.head.pitch = L(w, m.head.pitch, 0.3f);
            }
        }

        // накладки (рукава, штаны, куртка, шляпа) должны повторять изменённые части
        m.leftSleeve.copyTransform(m.leftArm);
        m.rightSleeve.copyTransform(m.rightArm);
        m.leftPants.copyTransform(m.leftLeg);
        m.rightPants.copyTransform(m.rightLeg);
        m.jacket.copyTransform(m.body);
        m.hat.copyTransform(m.head);
    }
}
