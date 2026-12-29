package com.antirat.shield;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AlertManager {

    private static final Logger LOG = LoggerFactory.getLogger("AntiRatShield");
    public static final String MS_SECURITY_URL = "https://account.microsoft.com/security";
    public static final String MS_ACTIVITY_URL = "https://account.live.com/Activity";

    private static final long COOLDOWN_MS = 5_000L;
    private static final int MAX_PENDING = 20;

    private static final ConcurrentHashMap<String, Long> LAST_ALERT_MS = new ConcurrentHashMap<>();
    private static final Queue<Component> PENDING_CHAT = new ConcurrentLinkedQueue<>();
    private static final ThreadLocal<Boolean> IN_ALERT = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final AtomicBoolean STATUS_SHOWN = new AtomicBoolean(false);

    private AlertManager() {}

    public static void alertBlocked(String eventKey, String toastTitle, String toastDetail,
                                    String chatReason, String source) {
        if (Boolean.TRUE.equals(IN_ALERT.get())) {
            return;
        }
        IN_ALERT.set(true);
        try {
            long now = System.currentTimeMillis();
            Long prev = LAST_ALERT_MS.get(eventKey);
            if (prev != null && (now - prev) < COOLDOWN_MS) {
                return;
            }
            LAST_ALERT_MS.put(eventKey, now);

            String safeSource = sanitize(source, 80);
            String safeReason = sanitize(chatReason, 140);
            String safeTitle = sanitize(toastTitle, 42);
            String safeDetail = sanitize(toastDetail, 64);

            LOG.error("[AntiRatShield] BLOCKED: {} (Source: {})", safeReason, safeSource);

            Component chatMsg = buildActionableAlert(
                    "BLOCKED: ",
                    safeReason + " (Source: " + safeSource + ") ",
                    true
            );
            dispatchToastAndChat(safeTitle, safeDetail, chatMsg);
        } finally {
            IN_ALERT.set(false);
        }
    }

    public static void alertUnblockableThreat(String jarName, List<String> reasons) {
        String safeJar = sanitize(jarName, 64);
        String joinedReasons = sanitize(String.join("; ", reasons), 220);

        LOG.error("[AntiRatShield] UNBLOCKABLE THREAT in {}: {}", safeJar, joinedReasons);

        MutableComponent chatMsg = Component.literal("[AntiRat Shield] ")
                .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD)
                .append(Component.literal("UNBLOCKABLE RISK in " + safeJar + ": ")
                        .withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
                .append(Component.literal(joinedReasons + " ")
                        .withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("Delete this mod & secure your account -> ")
                        .withStyle(ChatFormatting.GRAY))
                .append(buildResetLink())
                .append(Component.literal(" "))
                .append(buildActivityLink());

        dispatchToastAndChat(
                "Token Stealer / RAT Risk!",
                "Check chat: " + safeJar,
                chatMsg
        );
    }

    public static void postStartupSummary(int scannedCount, int flaggedCount) {
        if (flaggedCount > 0) {
            MutableComponent summary = Component.literal("[AntiRat Shield] ")
                    .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD)
                    .append(Component.literal("Scanned " + scannedCount + " mod(s): " + flaggedCount
                            + " mod(s) contain stealer patterns that CANNOT be blocked in-game! ")
                            .withStyle(ChatFormatting.RED))
                    .append(buildResetLink())
                    .append(Component.literal(" "))
                    .append(buildActivityLink());
            queueOrSendChat(summary);
        } else if (STATUS_SHOWN.compareAndSet(false, true)) {
            MutableComponent summary = Component.literal("[AntiRat Shield] ")
                    .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
                    .append(Component.literal("Scanned " + scannedCount + " mod(s): 0 stealer signatures found. ")
                            .withStyle(ChatFormatting.GREEN))
                    .append(Component.literal("(Note: No mod can block OS disk reads or native RATs.) ")
                            .withStyle(ChatFormatting.GRAY))
                    .append(buildResetLink());
            queueOrSendChat(summary);
        }
    }

    public static void flushPendingAlerts() {
        if (PENDING_CHAT.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        mc.execute(() -> {
            if (mc.player == null) {
                return;
            }
            Component msg;
            while ((msg = PENDING_CHAT.poll()) != null) {
                mc.player.displayClientMessage(msg, false);
            }
        });
    }

    private static void dispatchToastAndChat(String title, String detail, Component chatMsg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            queuePending(chatMsg);
            return;
        }
        mc.execute(() -> {
            try {
                ToastManager toastManager = mc.getToastManager();
                if (toastManager != null) {
                    SystemToast.addOrUpdate(
                            toastManager,
                            SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                            Component.literal(title).withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                            Component.literal(detail).withStyle(ChatFormatting.YELLOW)
                    );
                }
                if (mc.player != null) {
                    mc.player.displayClientMessage(chatMsg, false);
                } else {
                    queuePending(chatMsg);
                }
            } catch (Throwable ignored) {
                queuePending(chatMsg);
            }
        });
    }

    private static void queueOrSendChat(Component chatMsg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            queuePending(chatMsg);
            return;
        }
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.displayClientMessage(chatMsg, false);
            } else {
                queuePending(chatMsg);
            }
        });
    }

    private static void queuePending(Component msg) {
        if (PENDING_CHAT.size() < MAX_PENDING) {
            PENDING_CHAT.offer(msg);
        }
    }

    private static MutableComponent buildActionableAlert(String prefix, String body, boolean includeBothLinks) {
        MutableComponent comp = Component.literal("[AntiRat Shield] ")
                .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD)
                .append(Component.literal(prefix).withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
                .append(Component.literal(body).withStyle(ChatFormatting.YELLOW))
                .append(buildResetLink());
        if (includeBothLinks) {
            comp.append(Component.literal(" ")).append(buildActivityLink());
        }
        return comp;
    }

    private static MutableComponent buildResetLink() {
        return Component.literal("[Reset Password & Sign Out]")
                .withStyle(Style.EMPTY
                        .withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(MS_SECURITY_URL)))
                        .withHoverEvent(new HoverEvent.ShowText(
                                Component.literal("Opens account.microsoft.com/security -> Change password & Sign out everywhere"))));
    }

    private static MutableComponent buildActivityLink() {
        return Component.literal("[Check Login Activity]")
                .withStyle(Style.EMPTY
                        .withColor(ChatFormatting.GOLD)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(MS_ACTIVITY_URL)))
                        .withHoverEvent(new HoverEvent.ShowText(
                                Component.literal("Opens account.live.com/Activity to review recent Microsoft sign-ins"))));
    }

    private static String sanitize(String input, int maxLen) {
        if (input == null || input.isBlank()) {
            return "unknown";
        }
        String cleaned = input.replace('\r', ' ').replace('\n', ' ').replace('\u00A7', '?').trim();
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen) + "..." : cleaned;
    }
}
