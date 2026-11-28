package com.dksmp.projection.mixin;

import com.dksmp.projection.ProjectionState;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Красит обводку вокруг тебя в синий цвет. */
@Mixin(Entity.class)
public class EntityMixin {

    @Inject(method = "getTeamColorValue", at = @At("HEAD"), cancellable = true)
    private void projection$outlineColor(CallbackInfoReturnable<Integer> cir) {
        if (ProjectionState.shouldOutline((Entity) (Object) this)) {
            cir.setReturnValue(ProjectionState.OUTLINE_COLOR);
        }
    }
}
