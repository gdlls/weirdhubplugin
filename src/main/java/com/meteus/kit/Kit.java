package com.meteus.kit;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class Kit {
    private final String id;
    private String displayName;
    private Material icon;
    private NamedTextColor color;

    private ItemStack[] armor = new ItemStack[4]; // Kit 규약: 0=투구, 1=흉갑, 2=레깅스, 3=부츠 (Bukkit 역순). CustomKitData(0=부츠)와 다름 — 직접 배열 복사 금지, KitEditorMenu처럼 슬롯 매핑할 것.
    private ItemStack[] items = new ItemStack[36];
    private ItemStack offHand;

    /**
     * 서버 전체 공통 배치: 원본 슬롯(0..40) -> 표시 슬롯(0..40).
     * /kit 커스터마이징에서 수정한 값이 모든 플레이어에게 동일하게 적용된다.
     */
    private volatile Map<Integer, Integer> layout = Map.of();

    private boolean mapDamaging;
    private boolean requiresIsolation;
    private int isolationRadius = 100;
    private boolean barrierEnabled = true;
    private String arenaShape = "SQUARE";
    private int floorY = 1;            // 격리 아레나 플랫폼 Y좌표 (-60~200)
    private int floorThickness = 3;    // 격리 아레나 플랫폼 두께 (1~20, 잔디 아래 dirt 레이어 수)
    private boolean underwater;        // 수중전 아레나 여부 (내부 물 채움 + 6면 배리어 밀폐)
    private boolean showHp = true;
    private boolean naturalRegen = true;
    private boolean hungerLocked = false;
    private boolean expAbsorption = true;
    private boolean attributeSwap = true;
    private boolean shieldStun = true;
    private boolean undying;
    private boolean voidEliminationEnabled;
    private double voidY = 0.0;

    public Kit(String id) {
        this.id = id;
        this.displayName = id;
        this.icon = Material.STONE;
        this.color = NamedTextColor.WHITE;
    }

    public String id() { return id; }
    public String displayName() { return displayName; }
    public Material icon() { return icon; }
    public NamedTextColor color() { return color; }

    private volatile net.kyori.adventure.text.Component cachedActionBar;

    public net.kyori.adventure.text.Component actionbarComponent() {
        net.kyori.adventure.text.Component c = cachedActionBar;
        if (c == null) {
            c = net.kyori.adventure.text.Component.text("선택된 킷: " + displayName, color);
            cachedActionBar = c;
        }
        return c;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
        this.cachedActionBar = null;
    }
    public void setIcon(Material icon) { this.icon = icon; }
    public void setColor(NamedTextColor color) {
        this.color = color;
        this.cachedActionBar = null;
    }

    public boolean isShowHp() { return showHp; }
    public void setShowHp(boolean showHp) { this.showHp = showHp; }

    public boolean isNaturalRegen() { return naturalRegen; }
    public void setNaturalRegen(boolean naturalRegen) { this.naturalRegen = naturalRegen; }

    public boolean isHungerLocked() { return hungerLocked; }
    public void setHungerLocked(boolean hungerLocked) { this.hungerLocked = hungerLocked; }

    public boolean isExpAbsorption() { return expAbsorption; }
    public void setExpAbsorption(boolean expAbsorption) { this.expAbsorption = expAbsorption; }

    public boolean isAttributeSwap() { return attributeSwap; }
    public void setAttributeSwap(boolean attributeSwap) { this.attributeSwap = attributeSwap; }

    public boolean isShieldStun() { return shieldStun; }
    public void setShieldStun(boolean shieldStun) { this.shieldStun = shieldStun; }

    public boolean isUndying() { return undying; }
    public void setUndying(boolean undying) { this.undying = undying; }

    public boolean isVoidEliminationEnabled() { return voidEliminationEnabled; }
    public void setVoidEliminationEnabled(boolean voidEliminationEnabled) { this.voidEliminationEnabled = voidEliminationEnabled; }

    public double voidY() { return voidY; }
    public void setVoidY(double voidY) { this.voidY = Math.max(-256.0, Math.min(320.0, voidY)); }

    public boolean isMapDamaging() { return mapDamaging; }
    public void setMapDamaging(boolean mapDamaging) { this.mapDamaging = mapDamaging; }

    public boolean requiresIsolation() { return requiresIsolation; }
    public void setRequiresIsolation(boolean requiresIsolation) { this.requiresIsolation = requiresIsolation; }

    public int isolationRadius() { return isolationRadius; }
    public void setIsolationRadius(int isolationRadius) { this.isolationRadius = Math.max(5, Math.min(500, isolationRadius)); }

    public boolean isBarrierEnabled() { return barrierEnabled; }
    public void setBarrierEnabled(boolean barrierEnabled) { this.barrierEnabled = barrierEnabled; }

    public int floorY() { return floorY; }
    public void setFloorY(int floorY) { this.floorY = Math.max(-60, Math.min(200, floorY)); }

    public int floorThickness() { return floorThickness; }
    public void setFloorThickness(int floorThickness) { this.floorThickness = Math.max(1, Math.min(20, floorThickness)); }

    public String arenaShape() { return arenaShape != null ? arenaShape : "SQUARE"; }
    public boolean isCircle() { return "CIRCLE".equalsIgnoreCase(arenaShape); }
    public void setArenaShape(String shape) { this.arenaShape = "CIRCLE".equalsIgnoreCase(shape) ? "CIRCLE" : "SQUARE"; }

    public boolean isUnderwater() { return underwater; }
    public void setUnderwater(boolean underwater) { this.underwater = underwater; }

    public ItemStack[] armor() { return armor; }
    public void setArmor(ItemStack[] armor) {
        // 4칸 규격으로 정규화한다. 짧은 배열을 그대로 두면 apply() 의 armor.length >= 4 조건에서
        // 걸려 방어구가 통째로 지급되지 않는다.
        ItemStack[] norm = new ItemStack[4];
        if (armor != null) {
            for (int i = 0; i < Math.min(4, armor.length); i++) norm[i] = sanitize(armor[i]);
        }
        this.armor = norm;
    }

    public ItemStack[] items() { return items; }
    public void setItems(ItemStack[] items) {
        // 36칸 규격 정규화 (짧은 배열이 들어오면 apply의 arraycopy가 AIOOBE).
        ItemStack[] norm = new ItemStack[36];
        if (items != null) {
            for (int i = 0; i < Math.min(36, items.length); i++) norm[i] = sanitize(items[i]);
        }
        this.items = norm;
    }

    public ItemStack offHand() { return offHand; }
    public void setOffHand(ItemStack offHand) { this.offHand = sanitize(offHand); }

    public Map<Integer, Integer> layout() { return layout; }

    public void setLayout(Map<Integer, Integer> layout) {
        this.layout = sanitizeLayout(layout);
    }

    public void clearLayout() { this.layout = Map.of(); }

    private static Map<Integer, Integer> sanitizeLayout(Map<Integer, Integer> src) {
        if (src == null || src.isEmpty()) return Map.of();
        Map<Integer, Integer> out = new java.util.HashMap<>(src.size());
        for (Map.Entry<Integer, Integer> e : src.entrySet()) {
            Integer from = e.getKey();
            Integer to = e.getValue();
            if (from == null || to == null) continue;
            if (from < 0 || from >= 41 || to < 0 || to >= 41) continue;
            if (from.equals(to)) continue;
            out.put(from, to);
        }
        return out.isEmpty() ? Map.of() : Map.copyOf(out);
    }

    private static String encodeLayout(Map<Integer, Integer> layout) {
        if (layout == null || layout.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(layout.size() * 8);
        for (Map.Entry<Integer, Integer> e : layout.entrySet()) {
            if (sb.length() > 0) sb.append(',');
            sb.append(e.getKey()).append(':').append(e.getValue());
        }
        return sb.toString();
    }

    private static Map<Integer, Integer> decodeLayout(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        Map<Integer, Integer> out = new java.util.HashMap<>(4);
        try {
            for (String part : raw.split(",")) {
                int sep = part.indexOf(':');
                if (sep <= 0) continue;
                int from = Integer.parseInt(part.substring(0, sep).trim());
                int to = Integer.parseInt(part.substring(sep + 1).trim());
                if (from >= 0 && from < 41 && to >= 0 && to < 41) out.put(from, to);
            }
        } catch (Throwable ignored) {}
        return sanitizeLayout(out);
    }

    private ItemStack sanitize(ItemStack item) {
        if (item == null || item.getType().isAir()) return item;
        ItemStack clean = new ItemStack(item.getType(), item.getAmount());
        ItemMeta meta = item.getItemMeta();
        // 메타가 기본값뿐이면 메타 없는 스택으로 압축하고, 그 외에는 원본을 그대로 보존한다.
        // (종류별 블랙리스트는 새 메타 타입을 놓쳐 방패 문양·장전된 쇠뇌·폭죽 별·책 내용 같은
        //  데이터를 로드/저장 때마다 조용히 날린다. 기본 메타와 비교하면 미래 타입도 안전하다.)
        if (meta == null || meta.equals(clean.getItemMeta())) return clean;
        return item;
    }

    public boolean hasFood() {
        for (ItemStack it : items) {
            if (it != null && isFood(it.getType())) return true;
        }
        return offHand != null && isFood(offHand.getType());
    }

    private static boolean isFood(Material m) {
        return switch (m) {
            case COOKED_BEEF, COOKED_PORKCHOP, COOKED_CHICKEN, COOKED_SALMON, BREAD, MUSHROOM_STEW,
                 GOLDEN_APPLE, ENCHANTED_GOLDEN_APPLE, COOKED_MUTTON, COOKED_RABBIT -> true;
            default -> false;
        };
    }

    public void apply(Player player) {
        apply(player, null, this.hungerLocked);
    }

    public void apply(Player player, Map<Integer, Integer> customLayout) {
        apply(player, customLayout, this.hungerLocked);
    }

    public void apply(Player player, Map<Integer, Integer> customLayout, boolean effectiveHungerLocked) {
        PlayerInventory inv = player.getInventory();
        inv.clear();

        ItemStack[] base = new ItemStack[41];
        System.arraycopy(items, 0, base, 0, 36);
        if (armor != null && armor.length >= 4) {
            base[36] = armor[3]; // boots
            base[37] = armor[2]; // leggings
            base[38] = armor[1]; // chestplate
            base[39] = armor[0]; // helmet
        }
        base[40] = offHand;

        Map<Integer, Integer> effective = (customLayout == null || customLayout.isEmpty())
                ? this.layout : customLayout;
        if (effective == null || effective.isEmpty()) {
            for (int i = 0; i < 41; i++) {
                if (base[i] != null) inv.setItem(i, base[i].clone());
            }
        } else {
            for (int i = 0; i < 41; i++) {
                if (base[i] == null) continue;
                int target = effective.getOrDefault(i, i);
                // 갑옷 슬롯(36..39)은 해당 부위 원본(i == target) 또는 동일 슬롯 호환만 허용하고, 일반 아이템 유입을 차단.
                if (target < 0 || target >= 41 || (target >= 36 && target <= 39 && target != i)) {
                    target = i;
                }
                if (inv.getItem(target) != null) {
                    target = (i < 36 && inv.getItem(i) == null) ? i : firstFreeSlot(inv);
                }
                if (target < 0) continue;
                inv.setItem(target, base[i].clone());
            }
        }

        FoodPolicy.apply(player, effectiveHungerLocked);
    }

    private static int firstFreeSlot(PlayerInventory inv) {
        for (int s = 0; s < 36; s++) {
            try {
                if (inv.getItem(s) == null) return s;
            } catch (Throwable ignored) {}
        }
        return -1;
    }

    public void save(ConfigurationSection section) {
        section.set("displayName", displayName);
        section.set("icon", icon.name());
        section.set("color", color.toString());
        section.set("mapDamaging", mapDamaging);
        section.set("requiresIsolation", requiresIsolation);
        section.set("isolationRadius", isolationRadius);
        section.set("barrierEnabled", barrierEnabled);
        section.set("arenaShape", arenaShape());
        section.set("floorY", floorY);
        section.set("floorThickness", floorThickness);
        section.set("underwater", underwater);
        section.set("showHp", showHp);
        section.set("naturalRegen", naturalRegen);
        section.set("hungerLocked", hungerLocked);
        section.set("expAbsorption", expAbsorption);
        section.set("attributeSwap", attributeSwap);
        section.set("shieldStun", shieldStun);
        section.set("undying", undying);
        section.set("voidEliminationEnabled", voidEliminationEnabled);
        section.set("voidY", voidY);

        section.set("layout", encodeLayout(layout));
        section.set("armor", armor);
        section.set("items", items);
        section.set("offHand", offHand);
    }

    public static Kit load(String id, ConfigurationSection section) {
        Kit kit = new Kit(id);
        String displayName = section.getString("displayName", id);
        kit.displayName = (displayName == null || displayName.isBlank()) ? id : displayName;
        String iconName = section.getString("icon", "STONE");
        try {
            kit.icon = Material.valueOf(iconName == null ? "STONE" : iconName.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            kit.icon = Material.STONE;
        }
        
        // 설정에 color: (빈 값) 처럼 명시적 null 이 들어와도 로드 전체가 죽지 않게 한다.
        String colorName = section.getString("color", "white");
        kit.color = colorName == null ? null : NamedTextColor.NAMES.value(colorName.trim().toLowerCase(java.util.Locale.ROOT));
        if (kit.color == null) kit.color = NamedTextColor.WHITE;

        kit.mapDamaging = section.getBoolean("mapDamaging", false);
        kit.requiresIsolation = section.getBoolean("requiresIsolation", false);
        // yml 직접 수정으로 비정상 값이 들어와도 setter 클램프로 정규화 (셀 겹침/1M블록 plan 방지).
        kit.setIsolationRadius(section.getInt("isolationRadius", 100));
        kit.barrierEnabled = section.getBoolean("barrierEnabled", true);
        kit.setArenaShape(section.getString("arenaShape", "SQUARE"));
        kit.setFloorY(section.getInt("floorY", 1));
        kit.setFloorThickness(section.getInt("floorThickness", section.getInt("wallThickness", 3)));
        kit.underwater = section.getBoolean("underwater", kit.id.equalsIgnoreCase("UNDERWATER"));
        // AXE, UHC(난투장), DPOT/NPOT(POT) 킷은 기본적으로 HP 비표시
        boolean defaultShowHp = !kit.id.equalsIgnoreCase("AXE")
                && !kit.id.equalsIgnoreCase("UHC")
                && !kit.id.equalsIgnoreCase("DPOT")
                && !kit.id.equalsIgnoreCase("NPOT");
        kit.showHp = section.getBoolean("showHp", defaultShowHp);

        boolean defaultNaturalRegen = !kit.id.equalsIgnoreCase("SWORD") 
                && !kit.id.equalsIgnoreCase("AXE") 
                && !kit.id.equalsIgnoreCase("SUMO")
                && !kit.id.equalsIgnoreCase("BOXING")
                && !kit.id.equalsIgnoreCase("BOW");
        kit.naturalRegen = section.getBoolean("naturalRegen", defaultNaturalRegen);

        boolean defaultHungerLocked = kit.id.equalsIgnoreCase("SWORD") 
                || kit.id.equalsIgnoreCase("AXE")
                || kit.id.equalsIgnoreCase("SUMO")
                || kit.id.equalsIgnoreCase("BOXING")
                || kit.id.equalsIgnoreCase("BOW");
        kit.hungerLocked = section.getBoolean("hungerLocked", defaultHungerLocked);

        kit.expAbsorption = section.getBoolean("expAbsorption", true);
        kit.attributeSwap = section.getBoolean("attributeSwap", true);
        kit.shieldStun = section.getBoolean("shieldStun", true);

        boolean defaultUndying = kit.id.equalsIgnoreCase("SUMO") || kit.id.equalsIgnoreCase("BOXING");
        if (section.contains("undying")) {
            kit.undying = section.getBoolean("undying", defaultUndying);
        } else {
            // Backward compat: 옛 "invincible" 키
            kit.undying = section.getBoolean("invincible", defaultUndying);
        }
        kit.voidEliminationEnabled = section.getBoolean("voidEliminationEnabled", false);
        kit.setVoidY(section.getDouble("voidY", 0.0));

        List<?> loadedArmor = section.getList("armor");
        if (loadedArmor != null) {
            ItemStack[] arr = new ItemStack[4];
            for (int i = 0; i < Math.min(4, loadedArmor.size()); i++) {
                Object o = loadedArmor.get(i);
                if (o instanceof ItemStack) arr[i] = (ItemStack) o;
            }
            kit.setArmor(arr);
        }

        List<?> loadedItems = section.getList("items");
        if (loadedItems != null) {
            ItemStack[] arr = new ItemStack[36];
            for (int i = 0; i < Math.min(36, loadedItems.size()); i++) {
                Object o = loadedItems.get(i);
                if (o instanceof ItemStack) arr[i] = (ItemStack) o;
            }
            kit.setItems(arr);
        }

        Object loadedOffHand = section.get("offHand");
        if (loadedOffHand instanceof ItemStack) {
            kit.setOffHand((ItemStack) loadedOffHand);
        }

        // 공통 배치는 이전 버전 kits.yml 에 없을 수 있으므로 안전하게 기본값(빈 맵) 처리.
        kit.setLayout(decodeLayout(section.getString("layout", "")));

        return kit;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Kit kit)) return false;
        return Objects.equals(id, kit.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
