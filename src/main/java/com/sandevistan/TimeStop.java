package com.sandevistan;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.boss.dragon.EnderDragonPart;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.util.*;

/**
 * Настоящая остановка времени.
 * Замороженные сущности не тикают (см. WorldMixin), входящий урон копится и применяется при возобновлении времени.
 * Снаряды (стрелы и т.д.), выпущенные кастером во время остановки, тоже замирают и летят только когда время пойдёт.
 */
public final class TimeStop {
    public static final int Z_DURATION = 100;   // 5 c
    public static final int ULT_DURATION = 200; // 10 c: потом киберпсихоз
    public static final double Z_RADIUS = 24;
    public static final double ULT_RADIUS = 48;

    public static final class Freeze {
        public final UUID caster;
        public final boolean ult;
        public final long start, end;
        public final ServerWorld world;
        public final double radius;
        public final float mult;
        public final Map<UUID, Integer> members = new HashMap<>(); // uuid -> entity id
        public final Map<UUID, Float> stored = new HashMap<>();

        Freeze(UUID caster, boolean ult, long start, long end, ServerWorld world, double radius, float mult) {
            this.caster = caster; this.ult = ult; this.start = start; this.end = end;
            this.world = world; this.radius = radius; this.mult = mult;
        }
    }

    private static final Map<UUID, Freeze> BY_CASTER = new HashMap<>();
    private static final Map<UUID, Freeze> FROZEN = new HashMap<>();
    private static boolean dirty;

    private TimeStop() {}

    public static boolean isFrozen(Entity e) {
        return !FROZEN.isEmpty() && FROZEN.containsKey(e.getUuid());
    }

    public static boolean isCasting(UUID caster) {
        return BY_CASTER.containsKey(caster);
    }

    public static Freeze of(UUID caster) {
        return BY_CASTER.get(caster);
    }

    public static void init() {
        // Урон по замороженным не проходит, а копится
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (FROZEN.isEmpty()) return true;
            Freeze f = FROZEN.get(entity.getUuid());
            if (f == null) return true;
            if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;

            float total = f.stored.merge(entity.getUuid(), amount, Float::sum);
            if (entity.getWorld() instanceof ServerWorld sw) {
                sw.spawnParticles(ParticleTypes.CRIT, entity.getX(), entity.getBodyY(0.5), entity.getZ(), 8, 0.3, 0.4, 0.3, 0.3);
                sw.spawnParticles(Abilities.YELLOW, entity.getX(), entity.getBodyY(0.5), entity.getZ(), 6, 0.3, 0.4, 0.3, 0.02);
                sw.playSound(null, entity.getBlockPos(), SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 0.7f, 0.5f);
            }
            if (source.getAttacker() instanceof ServerPlayerEntity sp) {
                sp.sendMessage(Text.translatable("msg.sandevistan.stored", String.format("%.0f", total * f.mult)), true);
            }
            return false;
        });

        // Снаряды кастера, появившиеся во время остановки, зависают в воздухе
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (BY_CASTER.isEmpty()) return;
            if (entity instanceof ProjectileEntity pr && pr.getOwner() instanceof ServerPlayerEntity sp) {
                Freeze f = BY_CASTER.get(sp.getUuid());
                if (f != null && !FROZEN.containsKey(entity.getUuid())) add(f, entity);
            }
        });
    }

    private static void add(Freeze f, Entity e) {
        f.members.put(e.getUuid(), e.getId());
        FROZEN.put(e.getUuid(), f);
        dirty = true;
    }

    private static boolean accept(ServerPlayerEntity p, Entity x) {
        return !(x instanceof PlayerEntity) && !(x instanceof EnderDragonPart) && !x.isRemoved()
                && x != p.getVehicle() && !p.hasPassenger(x) && !FROZEN.containsKey(x.getUuid());
    }

    public static void start(ServerPlayerEntity p, boolean ult) {
        MinecraftServer s = p.getServer();
        ServerWorld w = p.getServerWorld();
        long now = s.getTicks();
        int dur = ult ? ULT_DURATION : Z_DURATION;
        double r = ult ? ULT_RADIUS : Z_RADIUS;

        Freeze f = new Freeze(p.getUuid(), ult, now, now + dur, w, r, ult ? 2f : 1.5f);
        BY_CASTER.put(p.getUuid(), f);

        for (Entity e : w.getOtherEntities(p, p.getBoundingBox().expand(r), x -> accept(p, x))) add(f, e);

        // Чужие игроки: не заморозить тик-циклом, поэтому обездвиживаем эффектами
        for (ServerPlayerEntity o : w.getPlayers(x -> x != p && !x.isSpectator() && x.squaredDistanceTo(p) <= r * r)) {
            o.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, dur, 10));
            o.addStatusEffect(new StatusEffectInstance(StatusEffects.MINING_FATIGUE, dur, 5));
            o.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, dur, 200));
            o.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, dur, 3));
        }

        w.playSound(null, p.getBlockPos(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 2f, 0.5f);
        w.playSound(null, p.getBlockPos(), SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 2f, 0.6f);
        w.playSound(null, p.getBlockPos(), SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.PLAYERS, ult ? 2f : 0.8f, 0.5f);
        dirty = true;
    }

    public static void tick(MinecraftServer s) {
        long now = s.getTicks();

        if (!BY_CASTER.isEmpty()) {
            for (Freeze f : new ArrayList<>(BY_CASTER.values())) {
                ServerPlayerEntity pl = s.getPlayerManager().getPlayer(f.caster);
                if (now >= f.end || pl == null || !pl.isAlive()) {
                    end(s, f, f.ult && now >= f.end && pl != null && pl.isAlive());
                    continue;
                }
                Abilities.markActive(pl, f.ult ? 3 : 2, 6); // след держится, пока способность включена
                long t = now - f.start;
                // расходящаяся волна остановки времени
                if (t < 12) {
                    double rr = f.radius * (t + 1) / 12.0;
                    for (int i = 0; i < 40; i++) {
                        double a = i * Math.PI * 2 / 40;
                        double px = pl.getX() + Math.cos(a) * rr, pz = pl.getZ() + Math.sin(a) * rr;
                        f.world.spawnParticles(Abilities.YELLOW, px, pl.getY() + 0.3, pz, 1, 0, 0.2, 0, 0);
                        f.world.spawnParticles(ParticleTypes.ELECTRIC_SPARK, px, pl.getY() + 0.6, pz, 1, 0, 0.3, 0, 0.05);
                    }
                }
                if (now % 2 == 0) {
                    f.world.spawnParticles(Abilities.YELLOW, pl.getX(), pl.getY() + 1, pl.getZ(), 5, 0.3, 0.7, 0.3, 0.01);
                }
                if (now % 10 == 0) { // искры на замороженных
                    int n = 0;
                    for (UUID id : f.members.keySet()) {
                        Entity e = f.world.getEntity(id);
                        if (e instanceof LivingEntity le && le.isAlive()) {
                            f.world.spawnParticles(ParticleTypes.ELECTRIC_SPARK, le.getX(), le.getBodyY(0.5), le.getZ(), 4, 0.3, 0.5, 0.3, 0.05);
                            if (++n >= 40) break;
                        }
                    }
                }
            }
        }

        if (dirty || (now % 20 == 0 && !FROZEN.isEmpty())) {
            dirty = false;
            sendFrozen(s);
        }
    }

    private static void end(MinecraftServer s, Freeze f, boolean timedOut) {
        BY_CASTER.remove(f.caster);
        List<UUID> ids = new ArrayList<>(f.members.keySet());
        for (UUID id : ids) FROZEN.remove(id, f); // время пошло — дальше урон проходит как обычно
        dirty = true;

        ServerPlayerEntity pl = s.getPlayerManager().getPlayer(f.caster);
        DamageSource src = (pl != null && pl.isAlive())
                ? f.world.getDamageSources().playerAttack(pl)
                : f.world.getDamageSources().magic();

        boolean prev = Abilities.suppressKills;
        if (f.ult) Abilities.suppressKills = true; // добивание ультом не заряжает следующий ульт
        try {
            // киберпсихоз: время просто идёт дальше, урон не применяется, мобы остаются живыми целями для тела
            for (UUID id : timedOut ? Collections.<UUID>emptyList() : ids) {
                Entity e = f.world.getEntity(id);
                if (e instanceof LivingEntity le && le.isAlive()) {
                    float dmg = f.stored.getOrDefault(id, 0f) * f.mult;
                    if (f.ult && !(le instanceof ArmorStandEntity)) dmg += 25f; // «время догоняет»
                    if (dmg > 0) {
                        f.world.spawnParticles(ParticleTypes.EXPLOSION, le.getX(), le.getBodyY(0.5), le.getZ(), 1, 0, 0, 0, 0);
                        f.world.spawnParticles(Abilities.YELLOW, le.getX(), le.getBodyY(0.5), le.getZ(), 30, 0.4, 0.6, 0.4, 0.2);
                        le.damage(src, dmg);
                    }
                }
            }
        } finally {
            Abilities.suppressKills = prev;
        }

        if (pl != null) {
            f.world.playSound(null, pl.getBlockPos(), SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 2f, 0.7f);
            f.world.playSound(null, pl.getBlockPos(), SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, f.ult ? 2f : 0.8f, 0.6f);
            if (f.ult) { // ульт закончился — баффы снимаются
                pl.removeStatusEffect(StatusEffects.SPEED);
                pl.removeStatusEffect(StatusEffects.STRENGTH);
                pl.removeStatusEffect(StatusEffects.RESISTANCE);
                pl.removeStatusEffect(StatusEffects.REGENERATION);
            }
            if (timedOut && pl.isAlive()) { // не выключил за 10 секунд — киберпсихоз
                Psychosis.start(pl);
            }
        }
    }

    /** Игрок сам выключает ультимейт (повторное нажатие R). */
    public static void stopManually(ServerPlayerEntity p) {
        Freeze f = BY_CASTER.get(p.getUuid());
        if (f != null && f.ult) {
            end(p.getServer(), f, false);
            p.sendMessage(Text.translatable("msg.sandevistan.ult_off"), true);
            Fx.broadcastAnim(p, 5);
        }
    }

    private static void sendFrozen(MinecraftServer s) {
        for (ServerPlayerEntity pl : s.getPlayerManager().getPlayerList()) {
            List<Integer> ids = new ArrayList<>();
            for (Freeze f : BY_CASTER.values()) {
                if (f.world == pl.getServerWorld()) ids.addAll(f.members.values());
            }
            PacketByteBuf b = PacketByteBufs.create();
            b.writeInt(ids.size());
            for (int id : ids) b.writeInt(id);
            ServerPlayNetworking.send(pl, SandevistanMod.FREEZE_PACKET, b);
        }
    }

    public static void shutdown(MinecraftServer s) {
        BY_CASTER.clear();
        FROZEN.clear();
    }
}
