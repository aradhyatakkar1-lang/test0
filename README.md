# AntiRat Shield v1.2.0 (Fabric 1.21.11)

Open-source client hardening & static threat-alert mod for **Minecraft 1.21.11 (Fabric)** with zero external dependencies (does not require Fabric API).

## What It Blocks at Runtime
1. **Session Token Protection (`UserMixin`):** Intercepts unauthorized calls to `User.getAccessToken()` and `User.getSessionId()`, returning a fake token while keeping vanilla multiplayer and skins working.
2. **Auto-`/pay` Blocker (`ClientPacketListenerMixin` + `ConnectionMixin`):** Cancels silent mod-triggered financial commands (`/pay`, `/epay`, `/payall`, `/trade`, `/sendmoney`, `/wire`, `/money pay`, `/eco pay`, `/eco give`, `/bank transfer`) while allowing commands typed manually in chat.

## What It Alerts On (Unblockable Threat Scanner)
At startup, `ModFolderScanner` scans `.jar` files in your `mods/` folder in the background for high-risk stealer patterns that **no Fabric mod can block at runtime**:
- Discord webhook URLs (`discord.com/api/webhooks/`)
- Direct disk references to launcher/browser/Discord credential files (`launcher_accounts.json`, `Local Storage/leveldb`, etc.)
- Token-stealer combinations (session token references + outbound HTTP clients)
- Java reflection / `Unsafe` access targeting Minecraft token fields
- External OS shell/dropper execution (`ProcessBuilder` / `Runtime.getRuntime` + `powershell`/`cmd.exe`/`curl`)

When a threat is blocked or detected statically:
- Shows an immediate **in-game Toast popup** and **red Chat alert** naming the culprit mod/class and explaining whether it was blocked or cannot be blocked.
- Provides clickable in-game links to **Reset Password & Sign Out Everywhere** (`https://account.microsoft.com/security`) and **Check Login Activity** (`https://account.live.com/Activity`).
- Saves a full scan summary to `config/antirat-shield-report.txt`.

> **Honest Security Disclaimer:** This mod is a **hardening and early-warning layer**, not an OS sandbox. Heavily obfuscated or native-code RATs running inside the same JVM can still bypass static pattern scanning and Java hooks. Always scan untrusted mods before putting them in `mods/`.

## How to Build the `.jar` (GitHub Actions)
1. Upload the extracted `antirat-shield-1.21.11` folder contents to a **public** GitHub repository.
2. Open the **Actions** tab and wait for **Build Fabric 1.21.11 Mod** to finish (uses Java 21 + Gradle 9.2.0 + Fabric Loom 1.14.10).
3. Download the `antirat-shield-1.21.11-jars` artifact containing both `antirat-shield-1.2.0.jar` and `antirat-shield-1.2.0-sources.jar`.
