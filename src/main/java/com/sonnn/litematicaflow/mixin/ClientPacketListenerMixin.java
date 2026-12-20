package com.sonnn.litematicaflow.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.sonnn.litematicaflow.worldbinding.WorldBindingManager;

/**
 * Captures the server-sent hashed world seed on login and respawn (dimension / sub-server switch)
 * so Litematica Flow can distinguish 2+ overworlds on the same server.
 */
@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {

    @Inject(method = "handleLogin", at = @At("TAIL"))
    private void litematicaflow$onHandleLogin(ClientboundLoginPacket packet, CallbackInfo ci) {
        WorldBindingManager.getInstance().onLoginOrRespawn(packet.commonPlayerSpawnInfo().seed());
    }

    @Inject(method = "handleRespawn", at = @At("TAIL"))
    private void litematicaflow$onHandleRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
        WorldBindingManager.getInstance().onLoginOrRespawn(packet.commonPlayerSpawnInfo().seed());
    }
}
