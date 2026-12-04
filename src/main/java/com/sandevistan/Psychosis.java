package com.sandevistan;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.GameMode;
import org.joml.Vector3f;

import java.util.*;

/**
 * Киберпсихоз (8 с): тело игрока (отдельная сущность) бежит бить всех подряд и не получает урона,
 * а сам игрок становится наблюдателем и смотрит на своё тело со стороны. Потом всё возвращается на места.
 */
public final class Psychosis {
    public static final int DURATION = 160; // 8 секунд
    private static final DustParticleEffect RED = new DustParticleEffect(new Vector3f(1f, 0.1f, 0.2f), 1.5f);

    private static final class Session {
        final UUID owner;
        final ServerWorld world;
        final CyberBodyEntity body;
        final ArmorStandEntity cam;
        final int prevMode;
        final long end;
        double angle;
        double lastX, lastY, lastZ;
        float lastYaw;

        Session(UUID owner, ServerWorld world, CyberBodyEntity body, ArmorStandEntity cam, int prevMode, long end) {
            this.owner = owner; this.world = world; this.body = body; this.cam = cam;
            this.prevMode = prevMode; this.end = end;
            this.lastX = body.getX(); this.lastY = body.getY(); this.lastZ = body.getZ(); this.lastYaw = body.getYaw();
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Set<UUID> TEMP = new HashSet<>();

    private Psychosis() {}

    public static boolean isActive(UUID owner) {
        return SESSIONS.containsKey(owner);
    }

    public static int left(MinecraftServer s, UUID owner) {
        Session ss = SESSIONS.get(owner);
        return ss == null ? 0 : (int) Math.max(0, ss.end - s.getTicks());
    }

    public static void init() {
        // игрок вышел во время киберпсихоза — возвращаем всё на место
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Session ss = SESSIONS.get(handler.player.getUuid());
            if (ss != null) end(server, ss);
        });
        // страховка: если сервер упал в киберпсихозе, возвращаем режим игры при входе
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity p = handler.player;
            SandeState st = SandeState.get(server);
            SandeState.P d = st.of(p.getUuid());
            if (d.psychPrev >= 0 && !SESSIONS.containsKey(p.getUuid())) {
                p.changeGameMode(GameMode.byId(d.psychPrev));
                d.psychPrev = -1;
                st.markDirty();
            }
        });
        // «осиротевшие» тела/камеры (после краха) удаляем
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity.getCommandTags().contains("sande_tmp") && !TEMP.contains(entity.getUuid())) {
                world.getServer().execute(entity::discard);
            }
        });
    }

    public static void start(ServerPlayerEntity p) {
        if (SESSIONS.containsKey(p.getUuid())) return;
        MinecraftServer s = p.getServer();
        ServerWorld w = p.getServerWorld();
        SandeState st = SandeState.get(s);

        CyberBodyEntity body = new CyberBodyEntity(SandevistanMod.BODY, w);
        body.refreshPositionAndAngles(p.getX(), p.getY(), p.getZ(), p.getYaw(), 0f);
        body.setOwner(p.getUuid());
        body.setCustomName(p.getName());
        body.setCustomNameVisible(true);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            body.equipStack(slot, p.getEquippedStack(slot).copy());
            body.setEquipmentDropChance(slot, 0f);
        }
        TEMP.add(body.getUuid());
        w.spawnEntity(body);

        // невидимая «камера», вокруг которой игрок смотрит на своё тело
        ArmorStandEntity cam = new ArmorStandEntity(w, p.getX(), p.getY() + 3, p.getZ());
        cam.setInvisible(true);
        cam.setNoGravity(true);
        cam.setInvulnerable(true);
        cam.addCommandTag("sande_tmp");
        TEMP.add(cam.getUuid());
        w.spawnEntity(cam);

        SandeState.P d = st.of(p.getUuid());
        int prev = p.interactionManager.getGameMode().getId();
        d.psychPrev = prev;
        st.markDirty();

        SESSIONS.put(p.getUuid(), new Session(p.getUuid(), w, body, cam, prev, s.getTicks() + DURATION));

        p.changeGameMode(GameMode.SPECTATOR); // игрок не может ничего делать
        p.setCameraEntity(cam);
        p.sendMessage(Text.translatable("hud.sandevistan.psychosis"), true);

        w.playSound(null, body.getBlockPos(), SoundEvents.ENTITY_WARDEN_ROAR, SoundCategory.PLAYERS, 2f, 0.7f);
        w.spawnParticles(ParticleTypes.FLASH, body.getX(), body.getY() + 1, body.getZ(), 1, 0, 0, 0, 0);
    }

    public static void tick(MinecraftServer s) {
        if (SESSIONS.isEmpty()) return;
        long now = s.getTicks();
        for (Session ss : new ArrayList<>(SESSIONS.values())) {
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(ss.owner);
            if (p == null || now >= ss.end || !ss.body.isAlive()) {
                end(s, ss);
                continue;
            }
            ss.lastX = ss.body.getX(); ss.lastY = ss.body.getY(); ss.lastZ = ss.body.getZ(); ss.lastYaw = ss.body.getYaw();

            // камера кружит вокруг тела
            ss.angle += 0.045;
            double r = 5.5;
            double cx = ss.lastX + Math.cos(ss.angle) * r;
            double cz = ss.lastZ + Math.sin(ss.angle) * r;
            double eyeY = ss.lastY + 3.0;
            double dx = ss.lastX - cx, dy = (ss.lastY + 1.2) - eyeY, dz = ss.lastZ - cz;
            float yaw = (float) (MathHelper.atan2(dz, dx) * 57.29578) - 90f;
            float pitch = (float) (-(MathHelper.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 57.29578));
            ss.cam.refreshPositionAndAngles(cx, eyeY - ss.cam.getEyeHeight(EntityPose.STANDING), cz, yaw, pitch);
            if (p.getCameraEntity() != ss.cam) p.setCameraEntity(ss.cam); // даже если нажал Shift

            ss.world.spawnParticles(RED, ss.lastX, ss.lastY + 1, ss.lastZ, 4, 0.3, 0.7, 0.3, 0.02);
            if (now % 20 == 0) {
                ss.world.playSound(null, ss.body.getBlockPos(), SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 2f, 0.8f);
            }
        }
    }

    private static void end(MinecraftServer s, Session ss) {
        SESSIONS.remove(ss.owner);
        TEMP.remove(ss.body.getUuid());
        TEMP.remove(ss.cam.getUuid());

        ServerPlayerEntity p = s.getPlayerManager().getPlayer(ss.owner);
        if (p != null) {
            p.setCameraEntity(null);
            p.changeGameMode(GameMode.byId(ss.prevMode));
            p.teleport(ss.world, ss.lastX, ss.lastY, ss.lastZ, ss.lastYaw, 0f); // игрок возвращается в тело
            SandeState st = SandeState.get(s);
            st.of(p.getUuid()).psychPrev = -1;
            st.markDirty();
        }
        ss.world.spawnParticles(ParticleTypes.EXPLOSION, ss.lastX, ss.lastY + 1, ss.lastZ, 1, 0, 0, 0, 0);
        ss.world.playSound(null, ss.body.getBlockPos(), SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 2f, 0.6f);
        ss.body.discard();
        ss.cam.discard();
    }

    public static void shutdown(MinecraftServer s) {
        for (Session ss : new ArrayList<>(SESSIONS.values())) end(s, ss);
    }
}
