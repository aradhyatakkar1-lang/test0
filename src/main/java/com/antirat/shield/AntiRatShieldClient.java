package com.antirat.shield;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AntiRatShieldClient implements ClientModInitializer {

    private static final Logger LOG = LoggerFactory.getLogger("AntiRatShield");

    @Override
    public void onInitializeClient() {
        LOG.info("[AntiRatShield] Starting background static scan of mods folder for unblockable RAT/token-stealer patterns...");
        ModFolderScanner.scanModsAsync();
    }
}
