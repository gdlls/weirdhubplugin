package com.meteus.data;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class LayoutCodec {

    private LayoutCodec() {}

    static String serialize(Map<String, Map<Integer, Integer>> layouts) {
        if (layouts == null || layouts.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Map<Integer, Integer>> entry : layouts.entrySet()) {
            String rawKey = entry.getKey();
            if (rawKey == null || rawKey.isBlank() || entry.getValue() == null || entry.getValue().isEmpty()) continue;
            String key = com.meteus.kit.KitRegistry.canonicalKitId(rawKey)
                    .toUpperCase(Locale.ROOT)
                    .replace(";", "")
                    .replace(":", "")
                    .replace(",", "")
                    .replace(">", "");
            if (key.isEmpty()) continue;
            if (sb.length() > 0) sb.append(';');
            sb.append(key).append(':');
            boolean first = true;
            for (Map.Entry<Integer, Integer> e : entry.getValue().entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                if (!first) sb.append(',');
                sb.append(e.getKey()).append('>').append(e.getValue());
                first = false;
            }
        }
        return sb.toString();
    }

    static Map<String, Map<Integer, Integer>> deserialize(String s) {
        return deserialize(s, false);
    }

    static Map<String, Map<Integer, Integer>> deserializeForStorage(String s) {
        // A partially recovered profile must not be saved over the original payload.
        // Interactive/import paths can still use the tolerant decoder above.
        return deserialize(s, true);
    }

    private static Map<String, Map<Integer, Integer>> deserialize(String s, boolean strict) {
        Map<String, Map<Integer, Integer>> out = new HashMap<>();
        if (s == null || s.isBlank()) return out;
        for (String kitPart : s.split(";")) {
            int colon = kitPart.indexOf(':');
            if (colon <= 0 || kitPart.substring(0, colon).isBlank()) {
                if (strict) throw new IllegalArgumentException("Invalid kit layout: " + kitPart);
                continue;
            }
            String kitId = com.meteus.kit.KitRegistry.canonicalKitId(kitPart.substring(0, colon)).toUpperCase(Locale.ROOT);
            Map<Integer, Integer> map = new HashMap<>();
            for (String pair : kitPart.substring(colon + 1).split(",")) {
                int arrow = pair.indexOf('>');
                if (arrow <= 0) {
                    if (strict) throw new IllegalArgumentException("Invalid layout slot: " + pair);
                    continue;
                }
                try {
                    int src = Integer.parseInt(pair.substring(0, arrow).trim());
                    int dst = Integer.parseInt(pair.substring(arrow + 1).trim());
                    // Kit.apply는 0..40 지원 (36..39 갑옷, 40 겉날개).
                    if (src >= 0 && src <= 40 && dst >= 0 && dst <= 40) map.put(src, dst);
                    else if (strict) throw new IllegalArgumentException("Layout slot out of bounds: " + pair);
                } catch (NumberFormatException ignored) {
                    if (strict) throw new IllegalArgumentException("Invalid layout slot: " + pair, ignored);
                }
            }
            if (strict && map.isEmpty()) throw new IllegalArgumentException("Empty kit layout: " + kitId);
            if (!map.isEmpty()) out.put(kitId, map);
        }
        return out;
    }
}
