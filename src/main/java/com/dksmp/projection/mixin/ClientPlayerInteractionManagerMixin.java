package com.dksmp.projection.mixin;

import com.dksmp.projection.ProjectionState;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Скилл 2: удары по сущностям не уходят сразу, а запоминаются и "приходят" при повторном нажатии.
 * Обычные удары (и запомненные, когда они приходят) возвращают проклятую энергию.
 */
@Mixin(ClientPlayerInteractionManager.class)
public class ClientPlayerInteractionManagerMixin {

    @Inject(method = "attackEntity", at = @At("HEAD"), cancellable = true)
    private void projection$attack(PlayerEntity player, Entity target, CallbackInfo ci) {
        if (ProjectionState.skill2Active && !ProjectionState.releasing) {
            ProjectionState.onAttackAttempt(target);
            ci.cancel();
            return;
        }
        ProjectionState.onHitLanded(player, target);
    }
}
