package com.antirat.shield.mixin;

import com.antirat.shield.AlertManager;
import com.antirat.shield.CommandGuard;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientPacketListener.class, priority = Integer.MAX_VALUE)
public class ClientPacketListenerMixin {

    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void onSendCommand(String command, CallbackInfo ci) {
        checkCommand(command, ci);
    }

    @Inject(method = "sendUnattendedCommand", at = @At("HEAD"), cancellable = true)
    private void onSendUnattendedCommand(String command, Screen previousScreen, CallbackInfo ci) {
        checkCommand(command, ci);
    }

    @Inject(method = "handleLogin", at = @At("TAIL"))
    private void onHandleLogin(ClientboundLoginPacket packet, CallbackInfo ci) {
        AlertManager.flushPendingAlerts();
    }

    @Unique
    private static void checkCommand(String command, CallbackInfo ci) {
        if (!CommandGuard.isProtectedCommand(command)) {
            return;
        }
        String suspect = CommandGuard.findUnauthorizedCommandCaller();
        if (suspect != null) {
            AlertManager.alertBlocked(
                    "cmd:" + suspect,
                    "Auto-/pay Blocked!",
                    "Stopped /" + command,
                    "Blocked silent command /" + command + ".",
                    suspect
            );
            ci.cancel();
        }
    }
}
