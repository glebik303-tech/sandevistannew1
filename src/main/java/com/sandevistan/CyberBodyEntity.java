package com.sandevistan;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.ai.goal.WanderAroundFarGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import java.util.Optional;
import java.util.UUID;

/**
 * «Тело» игрока в киберпсихозе: выглядит как игрок (скин владельца, броня, предмет в руке),
 * бежит на всех мобов и игроков и не получает урона.
 */
public class CyberBodyEntity extends PathAwareEntity {
    private static final TrackedData<Optional<UUID>> OWNER =
            DataTracker.registerData(CyberBodyEntity.class, TrackedDataHandlerRegistry.OPTIONAL_UUID);

    public CyberBodyEntity(EntityType<? extends CyberBodyEntity> type, World world) {
        super(type, world);
        this.setInvulnerable(true);
        this.setPersistent();
        this.addCommandTag("sande_tmp");
    }

    public static DefaultAttributeContainer.Builder createBodyAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 20.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.42)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 5.0)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 40.0)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void initDataTracker() {
        super.initDataTracker();
        this.dataTracker.startTracking(OWNER, Optional.empty());
    }

    public void setOwner(UUID id) {
        this.dataTracker.set(OWNER, Optional.ofNullable(id));
    }

    public UUID getOwnerUuid() {
        return this.dataTracker.get(OWNER).orElse(null);
    }

    private ServerPlayerEntity getOwnerPlayer() {
        UUID id = getOwnerUuid();
        if (id != null && this.getWorld() instanceof ServerWorld sw) {
            return sw.getServer().getPlayerManager().getPlayer(id);
        }
        return null;
    }

    @Override
    protected void initGoals() {
        this.goalSelector.add(1, new SwimGoal(this));
        this.goalSelector.add(2, new MeleeAttackGoal(this, 1.6, true));
        this.goalSelector.add(5, new WanderAroundFarGoal(this, 1.0));
        // цель — любой моб или игрок (кроме себя, подобных тел, стоек и спектаторов/креатива)
        this.targetSelector.add(1, new ActiveTargetGoal<>(this, LivingEntity.class, 0, false, false, e ->
                e != this && e.isAlive()
                        && !(e instanceof CyberBodyEntity)
                        && !(e instanceof ArmorStandEntity)
                        && !(e instanceof PlayerEntity pl && (pl.isSpectator() || pl.isCreative()))));
    }

    @Override
    public boolean tryAttack(Entity target) {
        float dmg = (float) this.getAttributeValue(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        ServerPlayerEntity owner = getOwnerPlayer();
        DamageSource src = owner != null
                ? this.getWorld().getDamageSources().playerAttack(owner)
                : this.getWorld().getDamageSources().mobAttack(this);
        boolean hit = target.damage(src, dmg);
        if (hit) {
            this.swingHand(Hand.MAIN_HAND);
            if (target instanceof LivingEntity le) {
                float yaw = this.getYaw() * 0.017453292f;
                le.takeKnockback(0.6, MathHelper.sin(yaw), -MathHelper.cos(yaw));
            }
        }
        return hit;
    }

    /** Тело неуязвимо ко всему, кроме пустоты/команд kill. */
    @Override
    public boolean damage(DamageSource source, float amount) {
        if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.damage(source, amount);
        }
        return false;
    }

    @Override
    public boolean canImmediatelyDespawn(double distanceSquared) {
        return false;
    }
}
