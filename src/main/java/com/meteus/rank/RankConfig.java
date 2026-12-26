package com.meteus.rank;

import org.bukkit.configuration.file.FileConfiguration;

/**
 * {@code ranks:} 설정 노드.
 *
 * <p>랭크 자체는 코드에 정의되어 있고(지급 경로가 {@code /setrank} 뿐이므로),
 * 설정에서는 표시/권한 부여 방식만 조절한다.</p>
 */
public final class RankConfig {

    private final boolean grantVanillaOp;
    private final boolean sidebarLine;
    private final boolean chatPrefix;

    public RankConfig(FileConfiguration config) {
        this.grantVanillaOp = config.getBoolean("ranks.grant-vanilla-op", true);
        this.sidebarLine = config.getBoolean("ranks.sidebar-line", true);
        this.chatPrefix = config.getBoolean("ranks.chat-prefix", true);
    }

    /** ADMIN/OWNER 에게 마인크래프트 OP(권한 레벨 4)를 자동 부여할지. */
    public boolean grantVanillaOp() {
        return grantVanillaOp;
    }

    /** 사이드바에 {@code 랭크 : ...} 줄을 표시할지. */
    public boolean sidebarLine() {
        return sidebarLine;
    }

    /** 전체 채팅에 랭크 접두사를 붙일지. */
    public boolean chatPrefix() {
        return chatPrefix;
    }
}
