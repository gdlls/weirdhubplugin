package com.meteus.battle;

import java.util.ArrayList;
import java.util.List;

/**
 * 리그전(라운드로빈) 일정 생성과 순위 계산. 서버 없이 돌아가는 순수 로직이라
 * 단위 테스트({@code verifySocial})에서 그대로 검증한다.
 */
public final class LeagueSchedule {

    private LeagueSchedule() {}

    /**
     * 팀 수 n 에 대해 "모든 팀이 한 번씩 서로 만나는" 단판 풀리그 일정을 만든다.
     * 반환되는 각 원소는 {@code [팀A 인덱스, 팀B 인덱스]} 이고 경기 순서대로 정렬돼 있다.
     *
     * <p>n이 1 이하이면 빈 일정. n=4 → 6경기, n=6 → 15경기.</p>
     */
    public static List<int[]> roundRobin(int teams) {
        List<int[]> out = new ArrayList<>();
        if (teams < 2) return out;
        for (int a = 0; a < teams; a++) {
            for (int b = a + 1; b < teams; b++) {
                out.add(new int[]{a, b});
            }
        }
        return out;
    }

    /** 총 경기 수: n*(n-1)/2. */
    public static int matchCount(int teams) {
        if (teams < 2) return 0;
        return teams * (teams - 1) / 2;
    }

    /**
     * 순위 계산. 승수 내림차순 → (동률이면) 패수 오름차순 → 팀 인덱스 오름차순.
     * 반환값은 팀 인덱스 배열이고, {@code ranking[0]} 이 우승 팀이다.
     */
    public static int[] ranking(int[] wins, int[] losses) {
        if (wins == null) return new int[0];
        int n = wins.length;
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        java.util.Arrays.sort(idx, (x, y) -> {
            int byWin = Integer.compare(wins[y], wins[x]);
            if (byWin != 0) return byWin;
            int lx = losses != null && x < losses.length ? losses[x] : 0;
            int ly = losses != null && y < losses.length ? losses[y] : 0;
            int byLoss = Integer.compare(lx, ly);
            if (byLoss != 0) return byLoss;
            return Integer.compare(x, y);
        });
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = idx[i];
        return out;
    }

    /**
     * 팀 인원을 teamSize 기준으로 나눈 팀 개수.
     * 자투리 인원은 마지막 팀에 합류하므로 올림 나눗셈을 쓴다.
     */
    public static int teamCount(int players, int teamSize) {
        if (players <= 0 || teamSize <= 0) return 0;
        return (players + teamSize - 1) / teamSize;
    }
}
