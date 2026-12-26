package com.meteus.rank;

import com.meteus.util.Text;
import net.kyori.adventure.text.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 서버 랭크(칭호) 계층 — {@code DEFAULT < YOUTUBER < MODERATOR < ADMIN < OWNER}.
 *
 * <p>랭크는 상점/토큰으로 살 수 없고 오직 {@code /setrank} 로만 지급된다.
 * (상점 할인·친구/파티/길드 한도·닉네임 색상 같은 혜택은 이 플러그인에 존재하지 않는
 * 개념이라 의도적으로 넣지 않았다.)</p>
 *
 * <p>enum 선언 순서가 곧 우선순위(precedence)다. 탭 목록 정렬, 명령어 권한,
 * 랭크 지급 가능 범위가 모두 {@link #ordinal()} 을 기준으로 계산된다.</p>
 */
public enum Rank {

    /** 랭크 없음 — 모든 신규 유저의 기본값. */
    DEFAULT("일반", "일반 유저", 0, "",
            "default", "none", "reset", "normal", "user", "일반", "유저", "해제"),

    /** 크리에이터 — 인게임 운영 권한은 없다. */
    YOUTUBER("유튜버", "크리에이터", 0,
            "<gradient:#FF1A1A:#FF7070><bold>YOUTUBER</bold></gradient>",
            "youtuber", "yt", "youtube", "유튜버", "유투버", "크리에이터"),

    /** 운영진 — 채팅 뮤트 등 최소 제재 권한(바닐라 권한 레벨 2 상당). */
    MODERATOR("운영진", "채팅/유저 제재", 2,
            "<gradient:#33FF55:#B8FFC4><bold>MODERATOR</bold></gradient>",
            "moderator", "mod", "모더레이터", "운영진", "매니저"),

    /** 관리자 — 서버 관리. 랭크 지급은 소유자와 서버 OP 4단계만 한다. */
    ADMIN("관리자", "서버 관리", 4,
            "<gradient:#3DB8FF:#D6F1FF><bold>ADMIN</bold></gradient>",
            "admin", "관리자", "어드민"),

    /** 소유자 — 최고 권한(랭크 계층의 정점). */
    OWNER("소유자", "최고 관리자", 4,
            "<gradient:#FFEB84:#FFB908><bold>OWNER</bold></gradient>",
            "owner", "오너", "소유자", "총괄", "최고관리자");

    private final String korean;
    private final String summary;
    /** 바닐라 마인크래프트 권한 레벨(0/2/4) 상당값. 표시·문서용이며 실제 판정은 {@link #isAtLeast}. */
    private final int permissionLevel;
    /** 채팅·탭·네임태그 접두사. DEFAULT 는 빈 컴포넌트. */
    private final Component prefix;
    /** {@code ADMIN } 형태(대괄호 없음)의 표시용 태그. DEFAULT 는 빈 컴포넌트. */
    private final Component tag;
    private final List<String> aliases;

    Rank(String korean, String summary, int permissionLevel, String miniPrefix, String... aliases) {
        this.korean = korean;
        this.summary = summary;
        this.permissionLevel = permissionLevel;
        this.prefix = miniPrefix == null || miniPrefix.isEmpty()
                ? Component.empty()
                : Text.mini(miniPrefix);
        this.tag = miniPrefix == null || miniPrefix.isEmpty()
                ? Component.empty()
                : this.prefix.append(Component.text(" "));
        List<String> keys = new ArrayList<>(aliases.length + 1);
        keys.add(name().toLowerCase(Locale.ROOT));
        for (String alias : aliases) {
            if (alias != null && !alias.isBlank()) keys.add(alias.trim().toLowerCase(Locale.ROOT));
        }
        this.aliases = List.copyOf(keys);
    }

    // ------------------------------------------------------------------ 표시

    /** 영어 태그(예: {@code MODERATOR}). DEFAULT 는 {@code DEFAULT}. */
    public String id() {
        return name();
    }

    /** 한글 이름(예: 운영진). */
    public String korean() {
        return korean;
    }

    /** 한 줄 설명. */
    public String summary() {
        return summary;
    }

    /** 채팅·탭·네임태그에 붙는 그라데이션 접두사. DEFAULT 는 {@code Component.empty()}. */
    public Component prefix() {
        return prefix;
    }

    /** 채팅 접두사 뒤에 붙일 한 칸 공백까지 포함한 {@code MODERATOR } 태그. DEFAULT 는 빈 컴포넌트. */
    public Component tag() {
        return tag;
    }

    /** 탭 목록 정렬 키 — 작을수록 위에 표시된다(OWNER 0 … DEFAULT 마지막). */
    public int tabOrder() {
        return values().length - 1 - ordinal();
    }

    /** 바닐라 권한 레벨 상당값. */
    public int permissionLevel() {
        return permissionLevel;
    }

    // ------------------------------------------------------------------ 계층

    public boolean isDefault() {
        return this == DEFAULT;
    }

    /** 운영진 이상인가(YOUTUBER 는 스태프가 아니다). */
    public boolean isStaff() {
        return isAtLeast(MODERATOR);
    }

    public boolean isAtLeast(Rank other) {
        return other != null && ordinal() >= other.ordinal();
    }

    public boolean isAtLeastModerator() {
        return isAtLeast(MODERATOR);
    }

    public boolean isAtLeastAdmin() {
        return isAtLeast(ADMIN);
    }

    public boolean isOwner() {
        return this == OWNER;
    }

    /** 이 랭크가 {@code other} 보다 엄격히 위인가. */
    public boolean outranks(Rank other) {
        return other != null && ordinal() > other.ordinal();
    }

    /** 랭크 관리 계층 판정: 자기보다 낮은 랭크만 지급/회수할 수 있다(명령 사용 권한은 별도). */
    public boolean canManage(Rank other) {
        return other != null && outranks(other);
    }

    // ------------------------------------------------------------------ 파싱

    /** 입력을 랭크로 해석한다(영어/한글/별칭). 모르는 값이면 {@code null}. */
    public static Rank parse(String raw) {
        if (raw == null) return null;
        String key = raw.trim().toLowerCase(Locale.ROOT);
        if (key.startsWith("@")) key = key.substring(1);
        if (key.isEmpty()) return null;
        for (Rank rank : values()) {
            if (rank.aliases.contains(key)) return rank;
        }
        return null;
    }

    /** 탭 완성용 — 소문자 정식 이름 목록. */
    public static List<String> ids() {
        List<String> out = new ArrayList<>(values().length);
        for (Rank rank : values()) out.add(rank.name().toLowerCase(Locale.ROOT));
        return out;
    }

    /** 표시용 — {@code "MODERATOR(운영진)"} 형태. */
    public String label() {
        return isDefault() ? "DEFAULT(일반)" : name() + "(" + korean + ")";
    }
}
