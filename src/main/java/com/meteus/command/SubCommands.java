package com.meteus.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 하위 명령어 별칭 표(영어 + 한국어).
 *
 * <p>같은 동작을 영어 정식 이름과 한국어 이름 어느 쪽으로 불러도 되게 하고,
 * 입력을 정식 이름 하나로 정규화한다. 탭 완성·도움말·오타 제안이 모두 이 표에서
 * 파생되므로, 별칭을 늘리려면 표에 한 줄만 추가하면 된다.</p>
 *
 * <pre>{@code
 * private static final SubCommands SUBS = SubCommands.of()
 *         .add("invite", "초대", "[닉네임]", "파티원 초대 (파티장)", "inv");
 * }</pre>
 */
final class SubCommands {

    /** 표 한 줄. {@code args} 는 도움말에 붙는 인자 표기(인자가 없으면 빈 문자열). */
    record Entry(String canonical, String korean, String args, String description) {}

    private final List<Entry> entries = new ArrayList<>();
    /** 별칭(소문자) → 정식 이름. */
    private final Map<String, String> index = new LinkedHashMap<>();

    private SubCommands() {}

    static SubCommands of() {
        return new SubCommands();
    }

    SubCommands add(String canonical, String korean, String args, String description, String... aliases) {
        entries.add(new Entry(canonical, korean, args == null ? "" : args, description));
        index.put(canonical, canonical);
        index.put(korean.toLowerCase(Locale.ROOT), canonical);
        for (String alias : aliases) index.put(alias.toLowerCase(Locale.ROOT), canonical);
        return this;
    }

    private static String key(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    /** 표 전체(읽기 전용). 별칭 누락·중복을 테스트로 확인할 때 쓴다. */
    List<Entry> entries() {
        return List.copyOf(entries);
    }

    /** 표에 있는 하위 명령어인지. (모르는 토큰을 닉네임으로 해석할 때 쓴다) */
    boolean isKnown(String raw) {
        String k = key(raw);
        return !k.isEmpty() && index.containsKey(k);
    }

    /** 입력을 정식 이름으로 바꾼다. 표에 없으면 소문자 원문을 그대로 돌려준다. */
    String resolve(String raw) {
        String k = key(raw);
        return index.getOrDefault(k, k);
    }

    /** 탭 완성: 한국어 이름을 먼저, 그다음 영어 정식 이름. */
    List<String> completion(String prefix) {
        String p = key(prefix);
        List<String> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e.korean().toLowerCase(Locale.ROOT).startsWith(p)) out.add(e.korean());
            if (e.canonical().toLowerCase(Locale.ROOT).startsWith(p) && !out.contains(e.canonical())) out.add(e.canonical());
        }
        return out;
    }

    /** 오타 제안: 가장 가까운 별칭. 너무 짧거나 먼 입력은 null. */
    String nearest(String raw) {
        String k = key(raw);
        if (k.length() < 2) return null;
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (String alias : index.keySet()) {
            if (Math.abs(alias.length() - k.length()) > 2) continue;
            int d = distance(alias, k);
            if (d < bestDistance) {
                bestDistance = d;
                best = alias;
            }
        }
        int limit = k.length() <= 4 ? 1 : 2;
        return bestDistance <= limit ? best : null;
    }

    /** 도움말 줄 묶음. 예) {@code /파티 초대 [닉네임] — 파티원 초대 (파티장)} */
    List<String> helpLines(String command) {
        List<String> out = new ArrayList<>(entries.size());
        for (Entry e : entries) {
            String base = e.korean().isEmpty() ? command : command + " " + e.korean();
            String head = e.args().isEmpty() ? base : base + " " + e.args();
            // 한국어 이름만 보여준다. 영어 정식 이름은 별칭으로 계속 동작하지만
            // 도움말에 같이 노출하면 같은 명령이 두 번 보여 혼란스럽다.
            out.add("<white>/" + head + "</white> <dark_gray>—</dark_gray> <gray>"
                    + e.description() + "</gray>");
        }
        return out;
    }

    /** 레벤슈타인 거리(편집 거리). 입력이 짧아 비용은 무시할 수 있다. */
    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return prev[b.length()];
    }
}
