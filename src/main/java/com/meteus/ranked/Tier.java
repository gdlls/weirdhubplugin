package com.meteus.ranked;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * mctiers/krtiers 계열 10단계 PvP 티어 (UNRANKED + LT5 ~ HT1).
 *
 * <p>티어는 고정 레이팅 구간이 아니라 {@link TierPolicy}가 결정한다:
 * <ul>
 *   <li>LT5 ~ LT2: 활성 유저 분포로 매일 보정되는 기준선 + 강등 버퍼</li>
 *   <li>HT2 / LT1 / HT1: 리더보드 좌석 (HT1은 종목당/종합 딱 1명)</li>
 * </ul>
 * 목표 비율(mctiers · krtiers 실측 분포 기준): LT5 26% · HT5 39% · LT4 21% · HT4 9.6% ·
 * LT3 2.3% · HT3 1% · LT2 이상 1.5% (그 안에서 HT2/LT1/HT1 은 좌석)
 */
public enum Tier {
    UNRANKED(-1, "§7", NamedTextColor.GRAY, false, "미배치", "배치 경기 진행 중"),
    LT5(0, "§8", NamedTextColor.DARK_GRAY, false, "입문", "아직 PvP가 서툰 단계 (두 번째로 많은 급간)"),
    HT5(1, "§7", NamedTextColor.GRAY, false, "PvP 할 줄 앎", "PvP 할 줄 앎, 가장 많은 유저가 있는 급간"),
    LT4(2, "§2", NamedTextColor.DARK_GREEN, false, "고인물 입문", "PvP 꽤 잘함, 여기부터 고인물. HT5와 위엄부터 다름"),
    HT4(3, "§a", NamedTextColor.GREEN, false, "PvP ㅈㄴ 잘함", "PvP ㅈㄴ 잘함, 일반 유저를 압도하는 실력"),
    LT3(4, "§3", NamedTextColor.DARK_AQUA, false, "고인물의 경지", "PvP 전문 유저 사이에서도 흔치 않은 고인물"),
    HT3(5, "§b", NamedTextColor.AQUA, false, "썩은물", "썩은물, 여기부터 인원수가 확 줄어듦"),
    LT2(6, "§5", NamedTextColor.DARK_PURPLE, false, "천외천", "미친 쌉고수, 여기부터 천외천"),
    HT2(7, "§d", NamedTextColor.LIGHT_PURPLE, true, "천외천 중의 천외천", "천외천 중에서도 천외천"),
    LT1(8, "§6", NamedTextColor.GOLD, true, "정상급", "HT1 바로 아래, 정상급 실력자"),
    HT1(9, "§c", NamedTextColor.RED, true, "1위", "딱 한 명, 최정상");

    /** 기준선으로 결정되는 절대 티어의 최상단 인덱스 (LT2). */
    public static final int MAX_ABSOLUTE_INDEX = 6;
    /** 고티어 검증 전 표시 상한 인덱스 (LT3). */
    public static final int VERIFY_CAP_INDEX = 4;

    private final int index;
    private final String legacyColor;
    private final NamedTextColor color;
    private final boolean bold;
    private final String tierTitle;
    private final String description;

    Tier(int index, String legacyColor, NamedTextColor color, boolean bold, String tierTitle, String description) {
        this.index = index;
        this.legacyColor = legacyColor;
        this.color = color;
        this.bold = bold;
        this.tierTitle = tierTitle;
        this.description = description;
    }

    /** -1(UNRANKED) ~ 9(HT1). */
    public int index() { return index; }
    public TextColor color() { return color; }
    public String tierTitle() { return tierTitle; }
    public String description() { return description; }
    public boolean isSeat() { return index > MAX_ABSOLUTE_INDEX; }
    public boolean isRanked() { return index >= 0; }

    /** "HT3" / "미배치" */
    public String shortName() { return this == UNRANKED ? "미배치" : name(); }

    /** 레거시 색 코드: "§b[HT3]" (HT2 이상은 굵게). */
    public String prefix() {
        return legacyColor + (bold ? "§l" : "") + "[" + shortName() + "]";
    }

    /** 레거시 색 코드 + 접두 문자(Retired 표기 등): "§8[RHT3]". */
    public String prefix(String marker) {
        return legacyColor + (bold ? "§l" : "") + "[" + marker + shortName() + "]";
    }

    /**
     * GUI/전적처럼 어두운 배경에서 읽혀야 하는 곳에 쓰는 고대비 색.
     * 기존 LT5(§8), LT4(§2), LT3(§3) 같은 어두운 색은 검은 유리판 위에서 거의 보이지 않았다.
     */
    public String uiColor() {
        return switch (this) {
            case UNRANKED -> "§7";
            case LT5 -> "§7";
            case HT5 -> "§f";
            case LT4, HT4 -> "§a";
            case LT3, HT3 -> "§b";
            case LT2, HT2 -> "§d";
            case LT1 -> "§6";
            case HT1 -> "§c";
        };
    }

    /** GUI용 고대비 라벨: "§b[HT3]", 저티어도 밝은 색으로 표시. */
    public String uiPrefix() {
        boolean bright = this == HT5 || this == HT4 || this == HT3 || this == HT2
                || this == LT1 || this == HT1;
        return uiColor() + (bright ? "§l" : "") + "[" + shortName() + "]";
    }

    /** MiniMessage 태그: "&lt;aqua&gt;[HT3]&lt;/aqua&gt;". */
    public String mini() {
        String c = NamedTextColor.NAMES.key(color);
        String body = "[" + shortName() + "]";
        if (bold) body = "<bold>" + body + "</bold>";
        return "<" + c + ">" + body + "</" + c + ">";
    }

    public Component badge() {
        Component c = Component.text("[" + shortName() + "]", color);
        return bold ? c.decorate(TextDecoration.BOLD) : c;
    }

    public static Tier fromIndex(int index) {
        for (Tier t : values()) {
            if (t.index == index) return t;
        }
        return index > HT1.index ? HT1 : UNRANKED;
    }

    public static Tier fromString(String name) {
        if (name == null) return UNRANKED;
        for (Tier t : values()) {
            if (t.name().equalsIgnoreCase(name.trim())) return t;
        }
        return UNRANKED;
    }
}
