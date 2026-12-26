package com.meteus.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;

public final class Text {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private Text() {}

    public static String clean(String s) {
        if (s == null) return "";
        return s.replace("\uFE0F", "").replace("\uFE0E", "");
    }

    public static Component legacy(String s) {
        return LEGACY.deserialize(clean(s));
    }

    public static Component mini(String s) {
        return MINI.deserialize(clean(s)).decoration(TextDecoration.ITALIC, false);
    }

    public static Component auto(String s) {
        if (s == null) return Component.empty();
        s = clean(s);
        if (s.indexOf('\u00a7') >= 0 || s.indexOf('<') < 0) return legacy(s);
        try {
            return mini(s);
        } catch (Throwable ignored) {
            // '<' 포함 레거시 문자열(<3 등)이 MiniMessage 파싱에 실패하면 레거시로 폴백.
            return legacy(s);
        }
    }

    /** {@code &} 색 코드를 섹션 기호로 바꾼 뒤 {@link #auto(String)} 로 판별한다. */
    public static Component colored(String s) {
        if (s == null) return Component.empty();
        return auto(ampersandColors(s));
    }

    public static String ampersandColors(String s) {
        if (s == null) return "";
        char[] chars = s.toCharArray();
        final String codes = "0123456789abcdefklmnorx";
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] != '&') continue;
            char lower = chars[i + 1];
            if (lower >= 'A' && lower <= 'Z') lower = (char) (lower - 'A' + 'a');
            if (codes.indexOf(lower) >= 0) {
                chars[i] = '\u00a7';
                chars[i + 1] = lower;
            }
        }
        return new String(chars);
    }

    /**
     * 공백을 제외한 <b>보이는 글자에만</b> 색을 균등 배분한 그라데이션.
     *
     * <p>MiniMessage 의 {@code <gradient>} 는 공백도 한 칸으로 세기 때문에
     * {@code "내 전적"}처럼 띄어쓰기가 들어가면 글자별 색 변화가 고르지 않게 보인다.
     * 홀로그램처럼 크게 확대되는 짧은 타이틀에서 그 단차가 눈에 띄어서 직접 계산한다.</p>
     */
    public static Component gradient(String s, String fromHex, String toHex) {
        String text = clean(s);
        int[] from = rgb(fromHex);
        int[] to = rgb(toHex);
        if (from == null || to == null) return mini(s);

        int visible = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) != ' ') visible++;
        }

        Component out = Component.empty();
        int index = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == ' ') {
                out = out.append(Component.text(" "));
                continue;
            }
            double t = visible <= 1 ? 0.0 : (double) index / (visible - 1);
            int r = (int) Math.round(from[0] + (to[0] - from[0]) * t);
            int g = (int) Math.round(from[1] + (to[1] - from[1]) * t);
            int b = (int) Math.round(from[2] + (to[2] - from[2]) * t);
            out = out.append(Component.text(String.valueOf(ch),
                    net.kyori.adventure.text.format.TextColor.color(r, g, b)));
            index++;
        }
        return out.decorate(TextDecoration.BOLD);
    }

    private static int[] rgb(String hex) {
        if (hex == null) return null;
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        if (h.length() != 6) return null;
        try {
            return new int[]{
                    Integer.parseInt(h.substring(0, 2), 16),
                    Integer.parseInt(h.substring(2, 4), 16),
                    Integer.parseInt(h.substring(4, 6), 16)
            };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static Component item(String s) {
        return auto(s).decoration(TextDecoration.ITALIC, false);
    }

    public static Component item(net.kyori.adventure.text.format.TextColor color, String s) {
        return auto(s).color(color).decoration(TextDecoration.ITALIC, false);
    }

    public static List<Component> lore(String... lines) {
        List<Component> out = new ArrayList<>(lines.length);
        for (String line : lines) out.add(item(line));
        return out;
    }

    public static String plain(Component c) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(c);
    }

    /**
     * MiniMessage 태그 인젝션 방지. 닉네임·채팅 본문처럼 사용자 입력이 그대로
     * MiniMessage 문자열에 이어붙는 자리는 반드시 이걸 통과시킨다.
     * (예: 닉네임에 &lt;red&gt; 를 넣어 남의 채팅 색을 바꾸는 것을 막는다.)
     *
     * <p>여는 꺾쇠({@code <})만 이스케이프한다. 태그는 {@code <} 로만 시작할 수 있으므로
     * 이걸로 충분하고, 닫는 꺾쇠까지 이스케이프하면 MiniMessage 가 {@code \<red\>} 처럼
     * 잘못된 태그로 보고 역슬래시를 그대로 노출한다.</p>
     */
    public static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("<", "\\<");
    }

    /** 채팅 본문 정리: 색 코드(§) 제거 + 앞뒤 공백 제거. MiniMessage 이스케이프는 별도로 적용. */
    public static String sanitizeChat(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u00a7') {
                if (i + 1 < s.length() && s.charAt(i + 1) != '\u00a7') {
                    i++;
                }
                continue;
            }
            sb.append(c);
        }
        return sb.toString().trim();
    }
}
