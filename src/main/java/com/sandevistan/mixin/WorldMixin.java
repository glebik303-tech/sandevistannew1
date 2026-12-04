package com.sandevistan.mixin;

import com.sandevistan.FrozenState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/**
 * Настоящая остановка времени: замороженная сущность вообще не получает тик —
 * не двигается, не падает, не стареет, стрела висит в воздухе с сохранённой скоростью.
 */
@Mixin(World.class)
public abstract class WorldMixin {
    @Inject(method = "tickEntity", at = @At("HEAD"), cancellable = true)
    private void sande$freeze(Consumer<?> tickConsumer, Entity entity, CallbackInfo ci) {
        if (FrozenState.isFrozen(entity)) {
            // чтобы клиент не «дрожал» между предыдущей и текущей позицией
            entity.prevX = entity.getX();
            entity.prevY = entity.getY();
            entity.prevZ = entity.getZ();
            entity.lastRenderX = entity.getX();
            entity.lastRenderY = entity.getY();
            entity.lastRenderZ = entity.getZ();
            entity.prevYaw = entity.getYaw();
            entity.prevPitch = entity.getPitch();
            if (entity instanceof LivingEntity le) {
                le.prevBodyYaw = le.bodyYaw;
                le.prevHeadYaw = le.headYaw;
            }
            ci.cancel();
        }
    }
}
