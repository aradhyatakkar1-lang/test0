package com.antirat.shield.mixin;

import com.antirat.shield.AlertManager;
import net.minecraft.client.User;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = User.class, priority = Integer.MAX_VALUE)
public class UserMixin {

    @Unique
    private static final String FAKE_TOKEN = "FAKE_TOKEN_BLOCKED_BY_ANTIRAT_SHIELD";
    @Unique
    private static final StackWalker WALKER = StackWalker.getInstance();

    @Inject(method = "getAccessToken", at = @At("HEAD"), cancellable = true)
    private void onGetAccessToken(CallbackInfoReturnable<String> cir) {
        String suspect = findUnauthorizedCaller();
        if (suspect != null) {
            AlertManager.alertBlocked(
                    "token:" + suspect,
                    "Token Stealer Blocked!",
                    "Blocked " + suspect,
                    "Blocked unauthorized getAccessToken() call.",
                    suspect
            );
            cir.setReturnValue(FAKE_TOKEN);
        }
    }

    @Inject(method = "getSessionId", at = @At("HEAD"), cancellable = true)
    private void onGetSessionId(CallbackInfoReturnable<String> cir) {
        String suspect = findUnauthorizedCaller();
        if (suspect != null) {
            AlertManager.alertBlocked(
                    "session:" + suspect,
                    "Session Stealer Blocked!",
                    "Blocked " + suspect,
                    "Blocked unauthorized getSessionId() call.",
                    suspect
            );
            cir.setReturnValue("token:" + FAKE_TOKEN + ":00000000000000000000000000000000");
        }
    }

    @Unique
    private static String findUnauthorizedCaller() {
        List<String> frames = WALKER.walk(stream ->
                stream.map(StackWalker.StackFrame::getClassName)
                        .limit(16)
                        .toList()
        );

        for (String className : frames) {
            if (className.equals("net.minecraft.client.User")
                    || className.startsWith("com.antirat.shield.")
                    || className.startsWith("java.")
                    || className.startsWith("jdk.")
                    || className.startsWith("org.spongepowered.")
                    || className.startsWith("net.fabricmc.loader.")) {
                continue;
            }

            if (className.startsWith("net.minecraft.")
                    || className.startsWith("com.mojang.")) {
                return null;
            }

            return className;
        }
        return null;
    }
}
