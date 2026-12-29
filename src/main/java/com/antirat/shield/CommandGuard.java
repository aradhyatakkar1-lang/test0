package com.antirat.shield;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;

import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class CommandGuard {

    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private static final Set<String> SINGLE_COMMANDS = Set.of(
            "pay", "epay", "payall", "payconfirm", "payaccept",
            "trade", "sendmoney", "wire"
    );

    private static final Set<String> TWO_WORD_COMMANDS = Set.of(
            "money pay", "money send",
            "eco pay", "eco give",
            "bal pay", "bank pay", "bank transfer"
    );

    private CommandGuard() {}

    public static boolean isProtectedCommand(String rawCommand) {
        if (rawCommand == null) {
            return false;
        }
        String normalized = rawCommand.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1).trim();
        }
        if (normalized.isEmpty()) {
            return false;
        }

        String[] parts = normalized.split("\\s+");
        String base = parts[0];
        int colonIdx = base.lastIndexOf(':');
        if (colonIdx >= 0 && colonIdx + 1 < base.length()) {
            base = base.substring(colonIdx + 1);
        }

        if (SINGLE_COMMANDS.contains(base)) {
            return true;
        }
        if (parts.length >= 2 && TWO_WORD_COMMANDS.contains(base + " " + parts[1])) {
            return true;
        }
        return false;
    }

    public static String findUnauthorizedCommandCaller() {
        List<Class<?>> frames = WALKER.walk(stream ->
                stream.<Class<?>>map(StackWalker.StackFrame::getDeclaringClass)
                        .limit(24)
                        .toList()
        );

        for (Class<?> frame : frames) {
            String className = frame.getName();
            if (className.startsWith("com.antirat.shield.")
                    || className.startsWith("java.")
                    || className.startsWith("jdk.")
                    || className.startsWith("org.spongepowered.")
                    || className.startsWith("net.fabricmc.loader.")
                    || frame == Connection.class
                    || frame == ClientCommonPacketListenerImpl.class
                    || frame == ClientPacketListener.class) {
                continue;
            }

            if (className.startsWith("net.minecraft.") && Screen.class.isAssignableFrom(frame)) {
                return null;
            }

            return className;
        }
        return null;
    }
}
