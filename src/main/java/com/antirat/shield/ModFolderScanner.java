package com.antirat.shield;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class ModFolderScanner {

    private static final Logger LOG = LoggerFactory.getLogger("AntiRatShield");
    private static final String SELF_MARKER = "com/antirat/shield/AntiRatShieldClient.class";
    private static final int MAX_CLASS_BYTES = 2 * 1024 * 1024;
    private static final int MAX_JAR_SCAN_BYTES = 32 * 1024 * 1024;

    private record ScanFinding(String jarName, List<String> reasons) {}

    private ModFolderScanner() {}

    public static void scanModsAsync() {
        Thread scannerThread = new Thread(ModFolderScanner::runScan, "AntiRatShield-ModScanner");
        scannerThread.setDaemon(true);
        scannerThread.start();
    }

    private static void runScan() {
        Path gameDir = FabricLoader.getInstance().getGameDir();
        Path modsDir = gameDir.resolve("mods");
        if (!Files.isDirectory(modsDir)) {
            return;
        }

        int scannedCount = 0;
        List<ScanFinding> findings = new ArrayList<>();

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(modsDir, "*.jar")) {
            for (Path jarPath : stream) {
                if (!Files.isRegularFile(jarPath)) {
                    continue;
                }
                ScanResult result = scanJar(jarPath);
                if (result.isSelf) {
                    continue;
                }
                scannedCount++;
                if (!result.reasons.isEmpty()) {
                    findings.add(new ScanFinding(jarPath.getFileName().toString(), result.reasons));
                }
            }
        } catch (IOException e) {
            LOG.warn("[AntiRatShield] Could not scan mods folder: {}", e.getMessage());
            return;
        }

        writeReportFile(gameDir, scannedCount, findings);

        for (ScanFinding finding : findings) {
            AlertManager.alertUnblockableThreat(finding.jarName(), finding.reasons());
        }
        AlertManager.postStartupSummary(scannedCount, findings.size());
    }

    private static final class ScanResult {
        boolean isSelf = false;
        final List<String> reasons = new ArrayList<>();
    }

    private static final class SignalFlags {
        boolean selfMod;
        boolean discordWebhook;
        boolean launcherCredFile;
        boolean browserCredFile;
        boolean tokenMethodRef;
        boolean mcUserTokenFieldRef;
        boolean reflectionOrUnsafe;
        boolean outboundHttp;
        boolean processExec;
        boolean shellPayload;
    }

    private static ScanResult scanJar(Path jarPath) {
        ScanResult result = new ScanResult();
        SignalFlags flags = new SignalFlags();
        int[] totalRead = new int[]{0};

        try (InputStream fis = Files.newInputStream(jarPath)) {
            scanZipStream(fis, flags, totalRead, 0);
        } catch (Exception e) {
            LOG.debug("[AntiRatShield] Skipped unreadable JAR {}: {}", jarPath.getFileName(), e.getMessage());
            return result;
        }

        if (flags.selfMod) {
            result.isSelf = true;
            return result;
        }

        Set<String> reasons = new LinkedHashSet<>();
        if (flags.discordWebhook) {
            reasons.add("Discord webhook URL found (cannot block outbound webhook leaks)");
        }
        if (flags.launcherCredFile) {
            reasons.add("References Minecraft launcher credential files on disk (cannot block OS disk reads)");
        }
        if (flags.browserCredFile) {
            reasons.add("References browser/Discord token storage paths on disk (cannot block OS disk reads)");
        }
        if ((flags.tokenMethodRef || flags.mcUserTokenFieldRef) && flags.outboundHttp) {
            reasons.add("Token Stealer pattern: references Minecraft session token AND outbound HTTP");
        }
        if (flags.reflectionOrUnsafe && flags.mcUserTokenFieldRef) {
            reasons.add("Uses reflection/Unsafe on Minecraft User token fields (can bypass Mixin hooks)");
        }
        if (flags.processExec && flags.shellPayload) {
            reasons.add("Executes external OS/shell commands (cannot block external droppers)");
        }

        result.reasons.addAll(reasons);
        return result;
    }

    private static void scanZipStream(InputStream in, SignalFlags flags, int[] totalRead, int depth) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (totalRead[0] >= MAX_JAR_SCAN_BYTES) {
                    break;
                }
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (SELF_MARKER.equals(name)) {
                    flags.selfMod = true;
                    return;
                }

                if (name.endsWith(".class")) {
                    byte[] bytes = readBounded(zis, MAX_CLASS_BYTES, totalRead);
                    inspectClassBytes(bytes, flags);
                } else if (depth == 0 && name.startsWith("META-INF/jars/") && name.endsWith(".jar")) {
                    byte[] nested = readBounded(zis, 8 * 1024 * 1024, totalRead);
                    scanZipStream(new ByteArrayInputStream(nested), flags, totalRead, depth + 1);
                    if (flags.selfMod) {
                        return;
                    }
                }
            }
        }
    }

    private static byte[] readBounded(InputStream in, int maxBytes, int[] totalRead) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int remaining = Math.min(maxBytes, MAX_JAR_SCAN_BYTES - totalRead[0]);
        int n;
        while (remaining > 0 && (n = in.read(buf, 0, Math.min(buf.length, remaining))) != -1) {
            out.write(buf, 0, n);
            remaining -= n;
            totalRead[0] += n;
        }
        return out.toByteArray();
    }

    private static void inspectClassBytes(byte[] bytes, SignalFlags flags) {
        if (bytes.length == 0) {
            return;
        }
        String text = new String(bytes, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);

        if (text.contains("discord.com/api/webhooks/") || text.contains("discordapp.com/api/webhooks/")) {
            flags.discordWebhook = true;
        }

        if (text.contains("launcher_accounts.json")
                || text.contains("launcher_profiles.json")
                || text.contains("tlauncherprofiles.json")
                || (text.contains("accounts.json") && (text.contains("prism")
                        || text.contains("multimc")
                        || text.contains("feather")
                        || text.contains("lunar")
                        || text.contains("essential")))) {
            flags.launcherCredFile = true;
        }

        if (text.contains("local storage/leveldb")
                || text.contains("local storage\\leveldb")
                || (text.contains("login data") && text.contains("local state"))) {
            flags.browserCredFile = true;
        }

        if (text.contains("getaccesstoken")
                || text.contains("method_1674")
                || text.contains("getsessionid")
                || text.contains("method_1675")) {
            flags.tokenMethodRef = true;
        }

        boolean mentionsMcSessionClass = text.contains("net/minecraft/client/user")
                || text.contains("net/minecraft/client/session")
                || text.contains("net/minecraft/class_320");

        if (text.contains("field_1982")
                || (mentionsMcSessionClass && (text.contains("accesstoken") || text.contains("sessionid")))) {
            flags.mcUserTokenFieldRef = true;
        }

        if (text.contains("getdeclaredfield")
                || text.contains("setaccessible")
                || text.contains("sun/misc/unsafe")) {
            flags.reflectionOrUnsafe = true;
        }

        if (text.contains("httpurlconnection")
                || text.contains("java/net/http/httpclient")
                || text.contains("okhttp")
                || text.contains("openconnection")) {
            flags.outboundHttp = true;
        }

        if (text.contains("java/lang/processbuilder")
                || (text.contains("java/lang/runtime") && text.contains("getruntime"))) {
            flags.processExec = true;
        }

        if (text.contains("powershell")
                || text.contains("cmd.exe")
                || text.contains("curl ")
                || text.contains("wget ")
                || text.contains(".vbs")
                || text.contains(".bat")) {
            flags.shellPayload = true;
        }
    }

    private static void writeReportFile(Path gameDir, int scannedCount, List<ScanFinding> findings) {
        try {
            Path configDir = gameDir.resolve("config");
            Files.createDirectories(configDir);
            Path reportPath = configDir.resolve("antirat-shield-report.txt");

            StringBuilder sb = new StringBuilder();
            sb.append("AntiRat Shield Static Mod Scan Report\n");
            sb.append("Timestamp: ").append(Instant.now()).append("\n");
            sb.append("Mods scanned: ").append(scannedCount).append("\n");
            sb.append("Suspicious mods flagged: ").append(findings.size()).append("\n\n");
            sb.append("What AntiRat Shield BLOCKS at runtime:\n");
            sb.append("- Unauthorized User.getAccessToken() / User.getSessionId() calls\n");
            sb.append("- Silent mod-triggered /pay, /trade, /eco pay, /sendmoney commands\n\n");
            sb.append("What NO Fabric mod can block at runtime (flagged above if detected statically):\n");
            sb.append("- Direct OS disk reads (launcher_accounts.json, browser/Discord files)\n");
            sb.append("- Raw memory scraping, obfuscated native libraries, or external executables\n\n");

            if (findings.isEmpty()) {
                sb.append("Result: No known RAT/token-stealer bytecode signatures detected.\n");
            } else {
                sb.append("FLAGGED MODS (REMOVE IMMEDIATELY IF UNTRUSTED):\n");
                for (ScanFinding f : findings) {
                    sb.append("- ").append(f.jarName()).append("\n");
                    for (String r : f.reasons()) {
                        sb.append("    * ").append(r).append("\n");
                    }
                }
                sb.append("\nReset Microsoft password & Sign out everywhere: ")
                        .append(AlertManager.MS_SECURITY_URL).append("\n");
                sb.append("Review Microsoft sign-in activity: ")
                        .append(AlertManager.MS_ACTIVITY_URL).append("\n");
            }

            Files.writeString(reportPath, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.debug("[AntiRatShield] Failed to write scan report: {}", e.getMessage());
        }
    }
}
