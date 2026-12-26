package com.meteus.battle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 파티 배틀의 한 팀. Bukkit 타입을 쓰지 않아 순수 로직으로 테스트할 수 있다.
 *
 * <p>리그전에서는 {@link #wins()}·{@link #losses()} 가 순위표의 근거가 된다.</p>
 */
public final class BattleTeam {

    private static final String[] COLOR_TAGS = {
            "aqua", "red", "yellow", "green", "light_purple", "gold", "blue", "white"
    };

    private final int index;
    private final String label;
    private final List<UUID> members = new ArrayList<>();
    private final Map<UUID, String> names = new LinkedHashMap<>();
    private int wins;
    private int losses;

    public BattleTeam(int index) {
        this.index = index;
        this.label = (index + 1) + "팀";
    }

    public int index() { return index; }
    public String label() { return label; }
    public String colorTag() { return COLOR_TAGS[Math.floorMod(index, COLOR_TAGS.length)]; }

    /** MiniMessage 문자열용 표시 이름: {@code <aqua>1팀</aqua>}. */
    public String display() {
        String tag = colorTag();
        return "<" + tag + ">" + label + "</" + tag + ">";
    }

    public void add(UUID uuid, String name) {
        if (uuid == null || members.contains(uuid)) return;
        members.add(uuid);
        names.put(uuid, name == null ? "알 수 없음" : name);
    }

    public List<UUID> members() { return List.copyOf(members); }
    public int size() { return members.size(); }
    public boolean contains(UUID uuid) { return uuid != null && members.contains(uuid); }
    public String nameOf(UUID uuid) { return names.get(uuid); }

    public int wins() { return wins; }
    public int losses() { return losses; }
    public int played() { return wins + losses; }

    public void recordWin() { wins++; }
    public void recordLoss() { losses++; }

    /** 순위표 한 줄: {@code <aqua>1팀</aqua> 2승 1패}. */
    public String scoreLine() {
        return display() + " <white>" + wins + "승</white> <red>" + losses + "패</red>";
    }

    /** 리그 순위표용 압축 문자열(디버그/로그). */
    public String debugId() {
        return label + "(" + wins + "-" + losses + ")";
    }
}
