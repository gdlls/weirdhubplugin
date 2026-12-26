package com.meteus.gui;

import com.meteus.data.MatchHistoryService;
import com.meteus.data.PlayerDataService;
import com.meteus.game.FFAManager;
import com.meteus.kit.KitRegistry;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.Plugin;

public record GuiServices(Plugin plugin, KitRegistry kitRegistry, FFAManager ffa, PlayerDataService data,
                          MatchHistoryService matchHistory, NamespacedKey originKey) {

    public static GuiServices create(Plugin plugin, KitRegistry kitRegistry, FFAManager ffa, PlayerDataService data,
                                     MatchHistoryService matchHistory) {
        return new GuiServices(plugin, kitRegistry, ffa, data, matchHistory, new NamespacedKey(plugin, "kc_origin"));
    }
}
