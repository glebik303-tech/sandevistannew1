package com.sandevistan;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.*;

public final class Abilities {
    public static final int MAX_KILLS = 5;
    /** Перезарядки способностей 1-4 в тиках (20 тиков = 1 сек). */
    public static final int[] COOLDOWN = {600, 160, 240, 400};

    /** true, пока ультимейт добивает цели: эти убийства не пополняют шкалу. */
    public static boolean suppressKills = false;

    public static final DustParticleEffect YELLOW = new DustParticleEffect(new Vector3f(1f, 0.85f, 0.1f), 1.4f);
    private static final Map<UUID, long[]> CD = new HashMap<>();
    /** Для визуала на клиентах: {до какого тика активен, режим 1=обычный 2=Z 3=ульт}. */
    private static final Map<UUID, long[]> ACTIVE = new HashMap<>();

    private Abilities() {}

    public static void markActive(ServerPlayerEntity p, int mode, int ticks) {
        long now = p.getServer().getTicks();
        long[] a = ACTIVE.get(p.getUuid());
        if (a != null && a[0] > now && a[1] > mode) return;
        ACTIVE.put(p.getUuid(), new long[]{now + ticks, mode});
    }

    // ---------------------------------------------------------------- использование

    public static void use(ServerPlayerEntity player, int id) {
        if (id < 0 || id > 4 || !player.isAlive() || player.isSpectator()) return;
        MinecraftServer server = player.getServer();
        SandeState st = SandeState.get(server);
        SandeState.P p = st.of(player.getUuid());

        if (!p.installed) {
            player.sendMessage(Text.translatable("msg.sandevistan.not_installed"), true);
            return;
        }
        ServerWorld w = player.getServerWorld();
        long now = server.getTicks();

        if (id == 4) { // УЛЬТИМЕЙТ (повторное нажатие — выключить)
            TimeStop.Freeze cur = TimeStop.of(player.getUuid());
            if (cur != null) {
                if (cur.ult) TimeStop.stopManually(player);
                return;
            }
            if (p.kills < MAX_KILLS) {
                player.sendMessage(Text.translatable("msg.sandevistan.ult_locked"), true);
                return;
            }
            p.kills = 0; // блокируется обратно, пока не будет ещё 5 убийств
            st.markDirty();
            ultimate(player);
            Fx.broadcastAnim(player, 4);
            return;
        }

        long[] cd = CD.computeIfAbsent(player.getUuid(), k -> new long[4]);
        if (cd[id] > now) {
            player.sendMessage(Text.translatable("msg.sandevistan.cooldown", (cd[id] - now + 19) / 20), true);
            return;
        }
        boolean ok = switch (id) {
            case 0 -> timeStop(player);
            case 1 -> dash(player, w);
            case 2 -> phantomStrike(player, w);
            default -> barrier(player, w);
        };
        if (ok) {
            cd[id] = now + COOLDOWN[id];
            Fx.broadcastAnim(player, id);
        }
    }

    // ---------------------------------------------------------------- способности

    /** 1. Остановка времени (5 с, радиус 24): всё вокруг замирает, урон копится. */
    private static boolean timeStop(ServerPlayerEntity player) {
        if (TimeStop.isCasting(player.getUuid())) return false;
        TimeStop.start(player, false);
        Fx.clock(player);
        markActive(player, 2, TimeStop.Z_DURATION);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, TimeStop.Z_DURATION, 4));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.HASTE, TimeStop.Z_DURATION, 2));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, TimeStop.Z_DURATION, 1));
        return true;
    }

    /** 2. Остаточный образ: рывок вперёд, оставляя за собой урон и след. */
    private static boolean dash(ServerPlayerEntity player, ServerWorld w) {
        Vec3d dir = player.getRotationVec(1f).normalize();
        Vec3d start = player.getPos();
        Set<LivingEntity> hit = new HashSet<>();
        Fx.dashBurst(player, start, dir);
        for (int i = 0; i < 9; i++) {
            Vec3d pt = start.add(dir.multiply(i));
            w.spawnParticles(YELLOW, pt.x, pt.y + 1, pt.z, 10, 0.2, 0.5, 0.2, 0);
            w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, pt.x, pt.y + 1, pt.z, 3, 0.2, 0.4, 0.2, 0.1);
            Box box = new Box(pt, pt).expand(1.3);
            for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, box,
                    x -> x != player && x.isAlive() && !(x instanceof ArmorStandEntity))) {
                if (hit.add(e)) e.damage(w.getDamageSources().playerAttack(player), 8f);
            }
        }
        player.setVelocity(dir.multiply(2.8));
        player.velocityModified = true;
        player.fallDistance = 0;
        markActive(player, 1, 16);
        w.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_PHANTOM_FLAP, SoundCategory.PLAYERS, 1.2f, 1.6f);
        return true;
    }

    /** 3. Призрачный удар: телепорт за спину ближайшего врага и мощный удар. */
    private static boolean phantomStrike(ServerPlayerEntity player, ServerWorld w) {
        LivingEntity target = near(w, player, 20).stream()
                .filter(e -> e instanceof HostileEntity || e instanceof PlayerEntity)
                .min(Comparator.comparingDouble(e -> e.squaredDistanceTo(player)))
                .orElse(null);
        if (target == null) {
            player.sendMessage(Text.translatable("msg.sandevistan.no_target"), true);
            return false;
        }
        w.spawnParticles(YELLOW, player.getX(), player.getY() + 1, player.getZ(), 25, 0.3, 0.6, 0.3, 0.02);

        Vec3d back = target.getPos().subtract(target.getRotationVec(1f).multiply(1.5, 0, 1.5));
        BlockPos bp = BlockPos.ofFloored(back.x, target.getY(), back.z);
        if (!w.getBlockState(bp).isAir() || !w.getBlockState(bp.up()).isAir()) back = target.getPos();

        double dx = target.getX() - back.x, dz = target.getZ() - back.z;
        float yaw = (float) (MathHelper.atan2(dz, dx) * 57.29578) - 90f;
        player.teleport(w, back.x, target.getY(), back.z, yaw, 0f);
        Fx.slashArc(player, target);
        markActive(player, 1, 16);

        target.damage(w.getDamageSources().playerAttack(player), 12f);
        w.spawnParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1, target.getZ(), 30, 0.4, 0.6, 0.4, 0.3);
        w.spawnParticles(YELLOW, back.x, target.getY() + 1, back.z, 25, 0.3, 0.6, 0.3, 0.02);
        w.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.5f, 0.7f);
        return true;
    }

    /** 4. Кинетический барьер: защита + ударная волна, отбрасывающая врагов. */
    private static boolean barrier(ServerPlayerEntity player, ServerWorld w) {
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 120, 2));
        Fx.dome(player);
        markActive(player, 1, 20);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.ABSORPTION, 120, 3));
        for (LivingEntity e : near(w, player, 5)) {
            Vec3d d = e.getPos().subtract(player.getPos()).multiply(1, 0, 1).normalize();
            e.addVelocity(d.x * 1.6, 0.5, d.z * 1.6);
            e.velocityModified = true;
            e.damage(w.getDamageSources().playerAttack(player), 4f);
        }
        for (int i = 0; i < 36; i++) {
            double a = i * Math.PI / 18;
            w.spawnParticles(YELLOW, player.getX() + Math.cos(a) * 4, player.getY() + 0.3, player.getZ() + Math.sin(a) * 4,
                    2, 0.1, 0.1, 0.1, 0);
        }
        w.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 0.8f, 1.4f);
        return true;
    }

    /** 5. УЛЬТИМЕЙТ «Лунный предел»: полная остановка времени 8 с, радиус 48, затем всё бьёт разом. */
    private static void ultimate(ServerPlayerEntity player) {
        TimeStop.start(player, true);
        player.sendMessage(Text.translatable("msg.sandevistan.ult_on"), true);
        Fx.ultBurst(player);
        markActive(player, 3, TimeStop.ULT_DURATION);
        int d = TimeStop.ULT_DURATION + 20;
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, d, 5));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, d, 2));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, d, 1));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, d, 1));
        player.getServerWorld().spawnParticles(ParticleTypes.FLASH, player.getX(), player.getY() + 1, player.getZ(), 1, 0, 0, 0, 0);
    }

    // ---------------------------------------------------------------- тик / синхронизация

    public static void tick(MinecraftServer server) {
        Fx.tick(server);
        TimeStop.tick(server);
        Psychosis.tick(server);
        long now = server.getTicks();
        if (now % 4 != 0) return;

        SandeState st = SandeState.get(server);
        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();

        List<UUID> implanted = new ArrayList<>();
        List<UUID> actIds = new ArrayList<>();
        List<Integer> actModes = new ArrayList<>();
        for (ServerPlayerEntity pl : players) {
            if (st.of(pl.getUuid()).installed) implanted.add(pl.getUuid());
            long[] a = ACTIVE.get(pl.getUuid());
            if (a != null && a[0] > now) {
                actIds.add(pl.getUuid());
                actModes.add((int) a[1]);
            }
        }

        for (ServerPlayerEntity pl : players) {
            SandeState.P p = st.of(pl.getUuid());
            PacketByteBuf b = PacketByteBufs.create();
            b.writeBoolean(p.installed);
            b.writeInt(p.kills);
            long[] cd = CD.get(pl.getUuid());
            for (int i = 0; i < 4; i++) b.writeInt(cd == null ? 0 : (int) Math.max(0, cd[i] - now));
            TimeStop.Freeze f = TimeStop.of(pl.getUuid());
            b.writeInt(f == null ? 0 : (int) Math.max(0, f.end - now));
            b.writeByte(f == null ? 0 : (f.ult ? 2 : 1));
            b.writeInt(Psychosis.left(server, pl.getUuid()));
            b.writeInt(implanted.size());
            for (UUID u : implanted) b.writeUuid(u);
            b.writeInt(actIds.size());
            for (int i = 0; i < actIds.size(); i++) {
                b.writeUuid(actIds.get(i));
                b.writeByte(actModes.get(i));
            }
            ServerPlayNetworking.send(pl, SandevistanMod.SYNC_PACKET, b);
        }
    }

    private static List<LivingEntity> near(ServerWorld w, Entity self, double r) {
        return w.getEntitiesByClass(LivingEntity.class, self.getBoundingBox().expand(r),
                e -> e != self && e.isAlive() && !(e instanceof ArmorStandEntity)
                        && !(e instanceof PlayerEntity pl && pl.isSpectator()));
    }
}
