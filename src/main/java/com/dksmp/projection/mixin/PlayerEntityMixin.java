package com.dksmp.projection.mixin;

import com.dksmp.projection.ProjectionState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Проклятый полёт: пока он включён, твой персонаж принимает позу плавания (как будто плывёшь по воздуху). */
@Mixin(PlayerEntity.class)
public class PlayerEntityMixin {

    @Inject(method = "updatePose", at = @At("RETURN"))
    private void projection$flightPose(CallbackInfo ci) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (ProjectionState.flightActive && self == MinecraftClient.getInstance().player) {
            self.setPose(EntityPose.SWIMMING);
        }
    }
}
