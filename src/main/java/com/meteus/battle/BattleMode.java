package com.meteus.battle;

/** 파티 배틀 모드. */
public enum BattleMode {
    /** 같은 파티를 무작위로 절반씩 갈라 붙이는 내전(단판). */
    RANDOM("내전"),
    /** 두 파티가 통째로 붙는 파티 대항전(단판). */
    VERSUS("파티 대항전"),
    /** 파티를 여러 팀으로 쪼개 풀리그로 돌리는 리그전. */
    LEAGUE("리그전");

    private final String label;

    BattleMode(String label) {
        this.label = label;
    }

    public String label() { return label; }
}
