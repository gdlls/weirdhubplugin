package com.meteus.listener;

import com.meteus.config.FFAConfig;
import com.meteus.motd.ImageMotdService;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.CachedServerIcon;

import java.io.File;

public class PingListener implements Listener {

    private final JavaPlugin plugin;
    private final FFAConfig config;
    private final ImageMotdService imageMotdService;
    private final CachedServerIcon icon;
    /** 서버 목록 핑은 초당 여러 번 올 수 있으므로 MOTD는 한 번만 파싱해 둔다. */
    private final Component configMotd;

    public PingListener(JavaPlugin plugin, FFAConfig config, ImageMotdService imageMotdService) {
        this.plugin = plugin;
        this.config = config;
        this.imageMotdService = imageMotdService;
        CachedServerIcon loadedIcon = null;
        String iconFileName = config != null ? config.serverIconFile() : null;
        if (iconFileName != null && !iconFileName.isEmpty()) {
            File iconFile = new File(plugin.getDataFolder(), iconFileName);
            try {
                if (iconFile.exists()) {
                    loadedIcon = Bukkit.loadServerIcon(iconFile);
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to load server icon: " + e.getMessage());
            }
        }
        this.icon = loadedIcon;
        String motd = config != null ? config.motd() : null;
        this.configMotd = motd != null && !motd.isEmpty() ? ImageMotdService.fallbackMotd(motd) : null;
    }

    @EventHandler
    public void onPing(com.destroystokyo.paper.event.server.PaperServerListPingEvent event) {
        if (icon != null) {
            event.setServerIcon(icon);
        }
        if (imageMotdService != null) {
            int reported = (event.getClient() != null) ? event.getClient().getProtocolVersion() : -1;
            int protocol = ImageMotdService.protocolForMotd(reported, ViaClientProtocol.read(event.getClient()));
            Component motd = imageMotdService.getMotd(protocol);
            if (motd != null) {
                event.motd(motd);
                return;
            }
        }
        if (configMotd != null) {
            event.motd(configMotd);
        }
    }
}

