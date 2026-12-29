package com.antirat.shield.mixin;

import com.antirat.shield.AlertManager;
import com.antirat.shield.CommandGuard;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Connection.class, priority = Integer.MAX_VALUE)
public class ConnectionMixin {

    @Inject(
            method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void onSendPacket(Packet<?> packet, ChannelFutureListener sendListener, boolean flush, CallbackInfo ci) {
        String command = null;
        if (packet instanceof ServerboundChatCommandPacket cmd) {
            command = cmd.command();
        } else if (packet instanceof ServerboundChatCommandSignedPacket signedCmd) {
            command = signedCmd.command();
        }
        if (command == null || !CommandGuard.isProtectedCommand(command)) {
            return;
        }

        String suspect = CommandGuard.findUnauthorizedCommandCaller();
        if (suspect != null) {
            AlertManager.alertBlocked(
                    "pkt:" + suspect,
                    "Auto-/pay Packet Blocked!",
                    "Stopped /" + command,
                    "Blocked raw command packet /" + command + ".",
                    suspect
            );
            ci.cancel();
        }
    }
}
