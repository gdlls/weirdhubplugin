package com.meteus.leaderboard;

public enum LeaderboardType {
    KILLS("킬 수", new String[]{"1일", "1달", "1년", "전체"}),
    KILLSTREAK("연킬 수", new String[]{"1일", "1달", "1년", "전체"}),
    CATEGORY_RATING("종목별 레이팅", new String[]{"SWORD", "AXE", "UHC", "POT"}),
    OVERALL_RATING("서버 전체 레이팅", new String[]{"전체 종합"});

    private final String displayName;
    private final String[] filters;

    LeaderboardType(String displayName, String[] filters) {
        this.displayName = displayName;
        this.filters = filters;
    }

    public String displayName() { return displayName; }
    public String[] filters() { return filters; }
}
