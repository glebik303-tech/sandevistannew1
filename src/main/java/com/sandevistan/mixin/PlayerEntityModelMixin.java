package com.sandevistan.mixin;

import com.sandevistan.client.ClientAnim;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Накладывает анимации способностей на модель игрока после обычной расстановки частей тела. */
@Mixin(PlayerEntityModel.class)
public abstract class PlayerEntityModelMixin {
    @Inject(method = "setAngles(Lnet/minecraft/entity/LivingEntity;FFFFF)V", at = @At("TAIL"), require = 0)
    private void sande$anim(LivingEntity entity, float limbAngle, float limbDistance, float animationProgress,
                            float headYaw, float headPitch, CallbackInfo ci) {
        if (ClientAnim.suppress || !(entity instanceof PlayerEntity)) return;
        ClientAnim.apply((PlayerEntityModel<?>) (Object) this, entity.getUuid(), animationProgress);
    }
}
