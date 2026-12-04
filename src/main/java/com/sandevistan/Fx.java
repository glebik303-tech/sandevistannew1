package com.sandevistan;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Анимированные эффекты способностей: частицы, растянутые на несколько тиков, и пакет анимации тела. */
public final class Fx {
    private static final DustParticleEffect CYAN = new DustParticleEffect(new Vector3f(0.4f, 0.9f, 1f), 1.2f);
    private static final DustParticleEffect WHITE = new DustParticleEffect(new Vector3f(1f, 1f, 1f), 1.0f);
    private static final DustParticleEffect RED = new DustParticleEffect(new Vector3f(1f, 0.15f, 0.25f), 1.5f);

    private static final class Task {
        final long at;
        final Runnable run;
        Task(long at, Runnable run) { this.at = at; this.run = run; }
    }

    private static final List<Task> TASKS = new ArrayList<>();

    private Fx() {}

    public static void later(MinecraftServer s, int delay, Runnable r) {
        TASKS.add(new Task(s.getTicks() + delay, r));
    }

    public static void tick(MinecraftServer s) {
        if (TASKS.isEmpty()) return;
        long now = s.getTicks();
        List<Task> due = new ArrayList<>();
        for (Iterator<Task> it = TASKS.iterator(); it.hasNext(); ) {
            Task t = it.next();
            if (t.at <= now) {
                it.remove();
                due.add(t);
            }
        }
        for (Task t : due) {
            try {
                t.run.run();
            } catch (Throwable ignored) {
                // эффект не должен ронять сервер
            }
        }
    }

    /** Сообщаем клиентам, что игрок применил способность (id 0-4, 5 = выключение ульта) — они проиграют анимацию тела. */
    public static void broadcastAnim(ServerPlayerEntity p, int id) {
        for (ServerPlayerEntity o : p.getServerWorld().getPlayers()) {
            if (o.squaredDistanceTo(p) > 96 * 96) continue;
            PacketByteBuf b = PacketByteBufs.create();
            b.writeUuid(p.getUuid());
            b.writeInt(id);
            ServerPlayNetworking.send(o, SandevistanMod.ANIM_PACKET, b);
        }
    }

    private static void place(ServerWorld w, ParticleEffect e, Vec3d c, double rx, double rz, double a, double b) {
        w.spawnParticles(e, c.x + rx * a, c.y + b, c.z + rz * a, 1, 0, 0, 0, 0);
    }

    /** Z / R: перед игроком собирается циферблат, стрелка вращается, в конце он рассыпается искрами. */
    public static void clock(ServerPlayerEntity p) {
        MinecraftServer s = p.getServer();
        for (int k = 0; k < 22; k++) {
            final int tick = k;
            later(s, k, () -> {
                if (!p.isAlive()) return;
                ServerWorld w = p.getServerWorld();
                Vec3d look = p.getRotationVec(1f);
                double fx = look.x, fz = look.z;
                double l = Math.hypot(fx, fz);
                if (l < 1e-4) { fx = 0; fz = 1; l = 1; }
                fx /= l; fz /= l;
                double rx = -fz, rz = fx;
                Vec3d c = p.getEyePos().add(fx * 1.9, -0.1, fz * 1.9);
                double R = 1.3;

                int shown = Math.min(12, (tick + 1) * 2); // циферблат «собирается»
                for (int i = 0; i < 24; i++) {
                    if (i / 2 >= shown) break;
                    double a = i * Math.PI / 12;
                    place(w, i % 6 == 0 ? WHITE : (i % 2 == 0 ? Abilities.YELLOW : CYAN), c, rx, rz, Math.sin(a) * R, Math.cos(a) * R);
                }
                double ha = tick * (Math.PI * 2 / 14); // стрелка делает оборот за 14 тиков
                for (int j = 1; j <= 6; j++) {
                    place(w, WHITE, c, rx, rz, Math.sin(ha) * R * j / 6.0, Math.cos(ha) * R * j / 6.0);
                }
                if (tick == 21) { // циферблат рассыпается
                    for (int i = 0; i < 24; i++) {
                        double a = i * Math.PI / 12;
                        double ox = rx * Math.sin(a), oz = rz * Math.sin(a), oy = Math.cos(a);
                        w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, c.x + ox * R, c.y + oy * R, c.z + oz * R, 2, ox * 0.2, oy * 0.2, oz * 0.2, 0.15);
                    }
                }
            });
        }
    }

    /** X: расходящиеся кольца в направлении рывка + звуковой хлопок в начале. */
    public static void dashBurst(ServerPlayerEntity p, Vec3d start, Vec3d dir) {
        MinecraftServer s = p.getServer();
        ServerWorld w = p.getServerWorld();
        Vec3d up = Math.abs(dir.y) > 0.95 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
        Vec3d u = dir.crossProduct(up).normalize();
        Vec3d v = u.crossProduct(dir).normalize();
        Vec3d c = start.add(0, 1.0, 0);
        w.spawnParticles(ParticleTypes.SONIC_BOOM, start.x, start.y + 1, start.z, 1, 0, 0, 0, 0);
        for (int k = 0; k < 5; k++) {
            final int kk = k;
            final double rad = 0.5 + k * 0.45;
            later(s, k, () -> {
                for (int i = 0; i < 20; i++) {
                    double a = i * Math.PI / 10;
                    Vec3d pt = c.add(dir.multiply(kk * 0.35)).add(u.multiply(Math.cos(a) * rad)).add(v.multiply(Math.sin(a) * rad));
                    w.spawnParticles(kk % 2 == 0 ? Abilities.YELLOW : CYAN, pt.x, pt.y, pt.z, 1, 0, 0, 0, 0);
                }
            });
        }
    }

    /** C: росчерк клинка, прорисовывающийся по дуге за несколько тиков. */
    public static void slashArc(ServerPlayerEntity p, Entity target) {
        MinecraftServer s = p.getServer();
        ServerWorld w = p.getServerWorld();
        double yaw = Math.toRadians(p.getYaw());
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw); // «вправо» относительно игрока
        Vec3d c = target.getPos().add(0, target.getHeight() * 0.6, 0);
        for (int i = 0; i <= 14; i++) {
            final int ii = i;
            later(s, i / 2, () -> {
                double k = (ii - 7) / 7.0;
                double x = k * 1.7;
                double y = -k * 1.0 + 0.3 * Math.cos(k * Math.PI / 2);
                w.spawnParticles(WHITE, c.x + rx * x, c.y + y, c.z + rz * x, 1, 0, 0, 0, 0);
                w.spawnParticles(ii % 2 == 0 ? CYAN : Abilities.YELLOW, c.x + rx * x, c.y + y, c.z + rz * x, 1, 0.05, 0.05, 0.05, 0);
                if (ii == 7) {
                    w.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 1, 0, 0, 0, 0);
                }
            });
        }
    }

    /** V: купол барьера расширяется кольцами за 8 тиков. */
    public static void dome(ServerPlayerEntity p) {
        MinecraftServer s = p.getServer();
        for (int k = 0; k < 8; k++) {
            final int kk = k;
            later(s, k, () -> {
                if (!p.isAlive()) return;
                ServerWorld w = p.getServerWorld();
                double R = 0.8 + kk * 0.45;
                for (int lat = 0; lat < 4; lat++) {
                    double la = Math.toRadians(lat * 28);
                    double rr = R * Math.cos(la), hh = R * Math.sin(la);
                    for (int i = 0; i < 24; i++) {
                        double a = i * Math.PI / 12;
                        w.spawnParticles(kk % 2 == 0 ? Abilities.YELLOW : CYAN,
                                p.getX() + Math.cos(a) * rr, p.getY() + 0.2 + hh, p.getZ() + Math.sin(a) * rr, 1, 0, 0, 0, 0);
                    }
                }
            });
        }
    }

    /** R: молнии вокруг, расходящиеся кольца по земле, столб света и циферблат. */
    public static void ultBurst(ServerPlayerEntity p) {
        MinecraftServer s = p.getServer();
        for (int i = 0; i < 3; i++) {
            later(s, i * 3, () -> {
                if (!p.isAlive()) return;
                ServerWorld w = p.getServerWorld();
                ThreadLocalRandom r = ThreadLocalRandom.current();
                LightningEntity bolt = EntityType.LIGHTNING_BOLT.create(w);
                if (bolt != null) {
                    bolt.refreshPositionAndAngles(p.getX() + r.nextDouble(-6, 6), p.getY(), p.getZ() + r.nextDouble(-6, 6), 0f, 0f);
                    bolt.setCosmetic(true); // без урона и огня
                    w.spawnEntity(bolt);
                }
            });
        }
        for (int k = 0; k < 12; k++) {
            final int kk = k;
            later(s, k, () -> {
                if (!p.isAlive()) return;
                ServerWorld w = p.getServerWorld();
                double R = 1.0 + kk * 1.8;
                for (int i = 0; i < 48; i++) {
                    double a = i * Math.PI / 24;
                    w.spawnParticles(kk % 2 == 0 ? Abilities.YELLOW : RED,
                            p.getX() + Math.cos(a) * R, p.getY() + 0.2, p.getZ() + Math.sin(a) * R, 1, 0, 0, 0, 0);
                }
            });
        }
        for (int k = 0; k < 20; k++) {
            later(s, k, () -> {
                if (!p.isAlive()) return;
                ServerWorld w = p.getServerWorld();
                for (int h = 0; h < 12; h++) {
                    w.spawnParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + h * 0.5, p.getZ(), 1, 0.15, 0, 0.15, 0.02);
                }
            });
        }
        clock(p);
    }
}
