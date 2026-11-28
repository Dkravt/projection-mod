package com.dksmp.projection.mixin;

import com.dksmp.projection.ProjectionState;
import net.minecraft.client.network.ClientCommonNetworkHandler;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Скилл 2: пока он включён, пакеты движения не уходят на сервер, а копятся в очереди.
 * Сервер видит тебя на старом месте. Когда нажимаешь скилл ещё раз, очередь отправляется.
 * Когда кадры кончились и ты замер, лишние пакеты просто выбрасываются.
 */
@Mixin(ClientCommonNetworkHandler.class)
public class ClientCommonNetworkHandlerMixin {

    @Inject(method = "sendPacket", at = @At("HEAD"), cancellable = true)
    private void projection$holdMovement(Packet<?> packet, CallbackInfo ci) {
        if (ProjectionState.skill2Active && packet instanceof PlayerMoveC2SPacket) {
            if (!ProjectionState.skill2Frozen) {
                ProjectionState.queue.add(packet);
            }
            ci.cancel();
        }
    }
}
