package com.meteus.game;

import com.meteus.kit.Kit;

public record DuelSettings(
    Kit kit,
    int targetWins,
    boolean showHp,
    boolean hungerLocked,
    boolean naturalRegen,
    boolean expAbsorption,
    boolean attributeSwap,
    boolean shieldStun
) {
    public DuelSettings {
        targetWins = Math.max(1, Math.min(targetWins, 10));
    }

    public static DuelSettings fromKit(Kit kit, int targetWins) {
        return new DuelSettings(
            kit,
            Math.max(1, Math.min(targetWins, 10)),
            kit != null && kit.isShowHp(),
            kit != null && kit.isHungerLocked(),
            kit == null || kit.isNaturalRegen(),
            kit == null || kit.isExpAbsorption(),
            kit == null || kit.isAttributeSwap(),
            kit == null || kit.isShieldStun()
        );
    }

    /**
     * 킷만 교체한다. 예전에는 {@link #fromKit} 의 토글 유도식을 그대로 복사해
     * 사용자가 DuelSettingsMenu 에서 고른 토글을 전부 덮어썼다.
     */
    public DuelSettings withKit(Kit newKit) {
        return new DuelSettings(newKit, targetWins, showHp, hungerLocked, naturalRegen,
                expAbsorption, attributeSwap, shieldStun);
    }

    public DuelSettings withTargetWins(int wins) {
        return new DuelSettings(kit, Math.max(1, Math.min(wins, 10)), showHp, hungerLocked, naturalRegen, expAbsorption, attributeSwap, shieldStun);
    }

    public DuelSettings withShowHp(boolean val) {
        return new DuelSettings(kit, targetWins, val, hungerLocked, naturalRegen, expAbsorption, attributeSwap, shieldStun);
    }

    public DuelSettings withHungerLocked(boolean val) {
        return new DuelSettings(kit, targetWins, showHp, val, naturalRegen, expAbsorption, attributeSwap, shieldStun);
    }

    public DuelSettings withNaturalRegen(boolean val) {
        return new DuelSettings(kit, targetWins, showHp, hungerLocked, val, expAbsorption, attributeSwap, shieldStun);
    }

    public DuelSettings withExpAbsorption(boolean val) {
        return new DuelSettings(kit, targetWins, showHp, hungerLocked, naturalRegen, val, attributeSwap, shieldStun);
    }

    public DuelSettings withAttributeSwap(boolean val) {
        return new DuelSettings(kit, targetWins, showHp, hungerLocked, naturalRegen, expAbsorption, val, shieldStun);
    }

    public DuelSettings withShieldStun(boolean val) {
        return new DuelSettings(kit, targetWins, showHp, hungerLocked, naturalRegen, expAbsorption, attributeSwap, val);
    }
}
