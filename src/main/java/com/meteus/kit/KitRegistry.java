package com.meteus.kit;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.ShulkerBox;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

public class KitRegistry {

    /**
     * 킷 메뉴에 표시할 고정 순서.
     * 소드 → 도끼 → DPOT → NPOT → UHC → SMP → MACE → 바닐라 → 스모 → 클래식 → 복싱 → BOW → 크리퍼 → COMBO → 수중전
     */
    public static final List<String> DISPLAY_ORDER = List.of(
            "SWORD", "AXE", "DPOT", "NPOT", "UHC", "SMP", "MACE", "VANILLA",
            "SUMO", "CLASSIC", "BOXING", "BOW", "CREEPER", "COMBO", "UNDERWATER");

    /** 예전 이름(크리스탈/CRYSTAL)으로 저장된 킷·데이터를 새 이름(VANILLA)으로 옮길 때 쓰는 별칭. */
    public static final String LEGACY_VANILLA_ID = "CRYSTAL";

    /** 킷 id 를 현재 정식 이름으로 정규화한다 (CRYSTAL → VANILLA). */
    public static String canonicalKitId(String id) {
        if (id == null) return null;
        return id.equalsIgnoreCase(LEGACY_VANILLA_ID) ? "VANILLA" : id;
    }

    /** 기존 kits.yml 에 남아 있는 예전 이름을 항상 요청된 이름으로 교정한다. */
    private static final Map<String, String> CANONICAL_NAMES = Map.ofEntries(
            Map.entry("SWORD", "소드"),
            Map.entry("AXE", "도끼"),
            Map.entry("DPOT", "DPOT"),
            Map.entry("NPOT", "NPOT"),
            Map.entry("UHC", "UHC"),
            Map.entry("SMP", "SMP"),
            Map.entry("MACE", "MACE"),
            Map.entry("VANILLA", "바닐라"),
            Map.entry("SUMO", "스모"),
            Map.entry("CLASSIC", "클래식"),
            Map.entry("BOXING", "복싱"),
            Map.entry("BOW", "BOW"),
            Map.entry("CREEPER", "크리퍼"),
            Map.entry("COMBO", "COMBO"),
            Map.entry("UNDERWATER", "수중전"),
            Map.entry("SWORD_PVP", "L-SWORD"));

    private final Plugin plugin;
    private final File file;
    // 키트 맵은 메인 스레드(관리 GUI)에서 수정되고 MatchHistory 등 IO 스레드에서 읽힌다.
    // 동기화하지 않은 LinkedHashMap은 동시 읽기/쓰기 시 CME/무한루프를 일으킬 수 있다.
    private final Map<String, Kit> kits = java.util.Collections.synchronizedMap(new LinkedHashMap<>());
    // Case-insensitive lookup index: lowercase(id) -> canonical(id). Keeps getKit() O(1)
    // even with many admin-defined kits, and tolerates user input like "/kit sword".
    private final Map<String, String> caseIndex = new HashMap<>();

    private void putKit(Kit kit) {
        synchronized (kits) {
            kits.put(kit.id(), kit);
            caseIndex.put(kit.id().toLowerCase(Locale.ROOT), kit.id());
        }
    }

    /**
     * id 또는 표시 이름(한글)으로 킷을 찾는다.
     * 듀얼 명령이 영어 id 만 받아서 한글 킷명으로는 신청할 수 없던 문제를 없앤다.
     */
    public Kit findKit(String input) {
        if (input == null || input.isBlank()) return null;
        Kit byId = getKit(input.trim());
        if (byId != null) return byId;
        String needle = input.trim();
        for (Kit kit : getKits()) {
            if (kit.displayName() != null && kit.displayName().equalsIgnoreCase(needle)) return kit;
        }
        return null;
    }

    private Kit removeKit(String id) {
        synchronized (kits) {
            Kit removed = kits.remove(id);
            if (removed != null) {
                caseIndex.remove(removed.id().toLowerCase(Locale.ROOT));
            } else if (id != null) {
                // Allow case-insensitive delete too for consistency.
                String canonical = caseIndex.remove(id.toLowerCase(Locale.ROOT));
                if (canonical != null) {
                    removed = kits.remove(canonical);
                }
            }
            return removed;
        }
    }

    public KitRegistry(Plugin plugin) {
        this.plugin = plugin;
        this.file = plugin != null ? new File(plugin.getDataFolder(), "kits.yml") : new File("kits.yml");
    }

    public void loadKits() {
        synchronized (kits) {
            kits.clear();
            caseIndex.clear();
        }
        if (!file.exists()) {
            plugin.getLogger().info("kits.yml not found, generating default kits...");
            generateDefaultKits();
            saveKits();
            return;
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        boolean migratedLegacyIds = false;
        for (String id : config.getKeys(false)) {
            ConfigurationSection sec = config.getConfigurationSection(id);
            if (sec != null) {
                try {
                    String canonicalId = canonicalKitId(id);
                    if (!canonicalId.equals(id)) {
                        // 크리스탈(CRYSTAL) → 바닐라(VANILLA) 개명: 저장된 킷을 새 id 로 옮긴다.
                        // Kit.id 는 final 이라 직렬화 후 새 id 로 다시 읽어 완전 복제한다.
                        YamlConfiguration scratch = new YamlConfiguration();
                        ConfigurationSection target = scratch.createSection(canonicalId);
                        Kit.load(id, sec).save(target);
                        putKit(Kit.load(canonicalId, target));
                        migratedLegacyIds = true;
                    } else {
                        putKit(Kit.load(id, sec));
                    }
                } catch (Exception e) {
                    plugin.getLogger().log(Level.SEVERE, "Failed to load kit: " + id, e);
                }
            }
        }
        if (migratedLegacyIds) {
            plugin.getLogger().info("[Kit] 레거시 킷 id 를 새 이름으로 이전했습니다 (CRYSTAL → VANILLA).");
            saveKits();
        }
        plugin.getLogger().info("Loaded " + kits.size() + " kits.");

        // 누락된 기본 킷이 있으면 자동으로 보충 등록
        boolean missingAdded = false;
        for (Kit def : getDefaultKitsList()) {
            // 대소문자/별칭을 반영한 조회를 써야 kits.yml 에 소문자 키(sword:)가 있어도
            // 기본 킷을 중복 등록해 관리자가 저장한 킷을 가리지 않는다.
            if (getKit(def.id()) == null) {
                putKit(def);
                missingAdded = true;
            }
        }
        if (missingAdded) {
            saveKits();
            plugin.getLogger().info("[Kit] 누락된 기본 킷을 추가 등록했습니다. 총 킷 수: " + kits.size());        }

        // 기존 서버의 초기 레거시 기본값 보정(1회만 실행 — /kitadmin 커스터마이징은 재시작/리로드 후에도 보존).
        java.io.File migratedMarker = (file != null && file.getParentFile() != null)
                ? new java.io.File(file.getParentFile(), ".kits_migrated_v2")
                : null;
        boolean runLegacyMigration = migratedMarker == null || !migratedMarker.exists();
        boolean hpCorrected = false;
        if (runLegacyMigration) {
            for (String noHpId : java.util.List.of("AXE", "UHC", "DPOT", "NPOT")) {
                Kit k = getKit(noHpId);
                if (k != null && k.isShowHp()) {
                    k.setShowHp(false);
                    hpCorrected = true;
                    if (plugin != null) plugin.getLogger().info("[Kit] " + noHpId + "의 잔존 showHp=true를 false로 자동 보정했습니다.");
                }
            }
            for (Map.Entry<String, String> entry : CANONICAL_NAMES.entrySet()) {
                Kit kit = getKit(entry.getKey());
                if (kit != null && !entry.getValue().equals(kit.displayName())) {
                    kit.setDisplayName(entry.getValue());
                    hpCorrected = true;
                }
            }
            for (String noIsoId : java.util.List.of("MACE", "SUMO")) {
                Kit k = getKit(noIsoId);
                if (k != null && k.requiresIsolation()) {
                    k.setRequiresIsolation(false);
                    hpCorrected = true;
                    if (plugin != null) plugin.getLogger().info("[Kit] " + noIsoId + "의 requiresIsolation=true를 false로 자동 보정했습니다.");
                }
            }
            if (getKit("ONEHIT") != null) {
                removeKit("ONEHIT");
                hpCorrected = true;
                if (plugin != null) plugin.getLogger().info("[Kit] 레거시 ONEHIT 킷을 제거했습니다.");
            }
            Kit lSwordKit = getKit("SWORD_PVP");
            if (lSwordKit != null && lSwordKit.icon() != Material.COPPER_SWORD) {
                lSwordKit.setIcon(Material.COPPER_SWORD);
                hpCorrected = true;
            }
            Kit creeperKit = getKit("CREEPER");
            if (creeperKit != null && creeperKit.icon() != Material.CREEPER_SPAWN_EGG) {
                creeperKit.setIcon(Material.CREEPER_SPAWN_EGG);
                hpCorrected = true;
            }
            Kit comboKit = getKit("COMBO");
            if (comboKit != null && comboKit.icon() != Material.PUFFERFISH) {
                comboKit.setIcon(Material.PUFFERFISH);
                hpCorrected = true;
            }
            Kit boxingKit = getKit("BOXING");
            if (boxingKit != null && boxingKit.icon() != Material.DIAMOND_CHESTPLATE) {
                boxingKit.setIcon(Material.DIAMOND_CHESTPLATE);
                hpCorrected = true;
            }
            Kit dpotKit = getKit("DPOT");
            if (dpotKit != null && dpotKit.icon() != Material.SPLASH_POTION) {
                dpotKit.setIcon(Material.SPLASH_POTION);
                hpCorrected = true;
            }
            if (migratedMarker != null) {
                try {
                    java.nio.file.Files.createDirectories(migratedMarker.getParentFile().toPath());
                    java.nio.file.Files.writeString(migratedMarker.toPath(), "v2\n");
                } catch (Throwable ignored) {}
            }
        }

        if (hpCorrected) {
            saveKits();
        }

        // If config is completely empty but file existed
        if (kits.isEmpty()) {
            generateDefaultKits();
            saveKits();
        }
    }

    public void saveKits() {
        java.util.List<Kit> snapshot;
        synchronized (kits) {
            snapshot = new ArrayList<>(kits.values());
        }
        YamlConfiguration config = new YamlConfiguration();
        for (Kit kit : snapshot) {
            ConfigurationSection sec = config.createSection(kit.id());
            kit.save(sec);
        }
        // 임시 파일에 쓴 뒤 원자적으로 교체한다. 기존처럼 파일에 바로 쓰면 저장 중
        // 서버가 죽었을 때 잘린 kits.yml 이 남고, 다음 부팅에서 그 반쪽 데이터가
        // 기본값 보충과 함께 영구 저장되어 관리자가 만든 킷이 사라진다.
        java.io.File parent = file.getAbsoluteFile().getParentFile();
        try {
            if (parent != null && !parent.exists()) parent.mkdirs();
            java.io.File tmp = parent != null
                    ? new java.io.File(parent, file.getName() + ".tmp")
                    : new java.io.File(file.getName() + ".tmp");
            config.save(tmp);
            try {
                java.nio.file.Files.move(tmp.toPath(), file.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                java.nio.file.Files.move(tmp.toPath(), file.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save kits.yml", e);
        }
    }

    public void registerKit(Kit kit) {
        putKit(kit);
        saveKits();
    }

    public void deleteKit(String id) {
        // getKit 과 동일한 별칭(CRYSTAL→VANILLA, L-SWORD/LSWORD→SWORD_PVP)을 해석해
        // "/kit delete l-sword" 처럼 별칭으로 지워도 실제로 삭제되게 한다.
        Kit kit = getKit(id);
        removeKit(kit != null ? kit.id() : id);
        saveKits();
    }

    public Kit getKit(String id) {
        if (id == null) return null;
        synchronized (kits) {
            Kit exact = kits.get(id);
            if (exact != null) return exact;
            String canonical = caseIndex.get(id.toLowerCase(Locale.ROOT));
            if (canonical == null && id.equalsIgnoreCase("CRYSTAL")) {
                canonical = caseIndex.get("crystal");
                if (canonical == null) canonical = caseIndex.get("vanilla");
            }
            if (canonical == null && id.equalsIgnoreCase("VANILLA")) {
                canonical = caseIndex.get("crystal");
                if (canonical == null) canonical = caseIndex.get("vanilla");
            }
            if (canonical == null && (id.equalsIgnoreCase("L-SWORD") || id.equalsIgnoreCase("LSWORD"))) {
                canonical = caseIndex.get("sword_pvp");
            }
            return canonical == null ? null : kits.get(canonical);
        }
    }

    public Collection<Kit> getKits() {
        // 동기화된 스냅샷을 반환해 호출부(비동기 포함)가 안전하게 순회하도록 한다.
        synchronized (kits) {
            return List.copyOf(kits.values());
        }
    }

    public List<Kit> getDefaultKitsList() {
        // 요청된 킷 메뉴 순서 그대로 기본 등록한다 (L-SWORD 는 신규 설치에서 제외).
        return List.of(
                createSwordKit(),
                createAxeKit(),
                createDPotKit(),
                createNPotKit(),
                createUHCKit(),
                createSMPKit(),
                createMaceKit(),
                createVanillaKit(),
                createSumoKit(),
                createClassicKit(),
                createBoxingKit(),
                createBowKit(),
                createCreeperKit(),
                createComboKit(),
                createUnderwaterKit()
        );
    }

    /**
     * 킷 메뉴/커스터마이징 메뉴가 공통으로 쓰는 표시 순서 스냅샷.
     * 관리자가 만든 추가 킷은 뒤에 붙고, 숨김 처리된 L-SWORD 는 제외한다.
     */
    public List<Kit> orderedKits() {
        List<Kit> out = new ArrayList<>(16);
        // 이미 담은 킷 판정은 Set 으로 한다 — 예전의 List#contains 는 킷 수에 대해 O(n²) 였고,
        // 이 메서드는 킷 메뉴를 열 때마다 호출된다.
        java.util.Set<Kit> added = new java.util.HashSet<>(32);
        synchronized (kits) {
            for (String id : DISPLAY_ORDER) {
                // kits.yml 키가 소문자(sword:)여도 고정 슬롯에 들어가도록 대소문자 무시 조회를 쓴다.
                Kit kit = getKit(id);
                if (kit != null && added.add(kit)) out.add(kit);
            }
            for (Kit kit : kits.values()) {
                if (added.contains(kit)) continue;
                if ("SWORD_PVP".equalsIgnoreCase(kit.id())) continue;
                added.add(kit);
                out.add(kit);
            }
        }
        return out;
    }

    // Default kits generation (backwards compatibility)
    private void generateDefaultKits() {
        // putKit 경유 필수: 대소문자 인덱스(caseIndex)가 함께 갱신돼야 getKit 대소문자 조회가 동작.
        for (Kit def : getDefaultKitsList()) {
            putKit(def);
        }
    }

    public Kit createSwordPvpKit() {
        Kit kit = new Kit("SWORD_PVP");
        kit.setDisplayName("L-SWORD");
        kit.setIcon(Material.COPPER_SWORD);
        kit.setColor(NamedTextColor.AQUA);
        kit.setShowHp(true);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                ench(Material.DIAMOND_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_LEGGINGS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.DIAMOND_SWORD, e(Enchantment.UNBREAKING, 3));
        kit.setItems(items);
        kit.setOffHand(item(Material.GOLDEN_APPLE, 2));

        return kit;
    }

    public Kit createCreeperKit() {
        Kit kit = new Kit("CREEPER");
        kit.setDisplayName("크리퍼");
        kit.setIcon(Material.CREEPER_SPAWN_EGG);
        kit.setColor(NamedTextColor.GREEN);
        kit.setShowHp(true);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(true);
        kit.setRequiresIsolation(true);

        kit.setArmor(new ItemStack[]{
                ench(Material.CHAINMAIL_HELMET, e(Enchantment.PROTECTION, 3)),
                ench(Material.CHAINMAIL_CHESTPLATE, e(Enchantment.PROTECTION, 3)),
                ench(Material.CHAINMAIL_LEGGINGS, e(Enchantment.PROTECTION, 3)),
                ench(Material.CHAINMAIL_BOOTS, e(Enchantment.PROTECTION, 3), e(Enchantment.FEATHER_FALLING, 4))
        });

        ItemStack[] items = new ItemStack[36];
        // 핫바 (Hotbar: slots 0 ~ 8)
        items[0] = ench(Material.STONE_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.FIRE_ASPECT, 2), e(Enchantment.KNOCKBACK, 2));
        items[1] = item(Material.CREEPER_SPAWN_EGG, 64);
        items[2] = item(Material.TOTEM_OF_UNDYING);
        items[3] = chargedCrossbow(e(Enchantment.QUICK_CHARGE, 1));
        items[4] = item(Material.TNT, 32);
        items[5] = item(Material.ENDER_PEARL, 16);
        items[6] = item(Material.GOLDEN_APPLE, 64);
        items[7] = item(Material.SHIELD);
        items[8] = item(Material.COBBLESTONE, 64);

        // 인벤토리 1번 줄 (Row 1: slots 9 ~ 17)
        items[9] = tippedArrow(PotionType.SLOWNESS, 10);
        items[10] = item(Material.CREEPER_SPAWN_EGG, 64);
        for (int i = 11; i <= 17; i++) items[i] = splash(PotionType.STRONG_HEALING);

        // 인벤토리 2번 줄 (Row 2: slots 18 ~ 26)
        items[18] = tippedArrow(PotionType.STRONG_HARMING, 10);
        items[19] = item(Material.CREEPER_SPAWN_EGG, 64);
        items[20] = splash(PotionType.STRONG_HEALING);
        items[21] = splash(PotionType.STRONG_HEALING);
        items[22] = ench(Material.GOLDEN_PICKAXE, e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3));
        for (int i = 23; i <= 26; i++) items[i] = splash(PotionType.STRONG_HEALING);

        // 인벤토리 3번 줄 (Row 3: slots 27 ~ 35)
        items[27] = item(Material.WATER_BUCKET);
        items[28] = item(Material.CREEPER_SPAWN_EGG, 64);
        items[29] = splash(PotionType.STRONG_HEALING);
        items[30] = ench(Material.BOW, e(Enchantment.POWER, 1), e(Enchantment.PUNCH, 2));
        items[31] = item(Material.COBWEB, 32);
        items[32] = item(Material.ENDER_PEARL, 16);
        items[33] = ench(Material.STONE_AXE, e(Enchantment.SHARPNESS, 5), e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3));
        items[34] = splash(PotionType.STRONG_HEALING);
        items[35] = item(Material.COBBLESTONE, 64);

        kit.setItems(items);
        kit.setOffHand(item(Material.TOTEM_OF_UNDYING));

        return kit;
    }

    public Kit createSumoKit() {
        Kit kit = new Kit("SUMO");
        kit.setDisplayName("스모");
        kit.setIcon(Material.LEAD);
        kit.setColor(NamedTextColor.GOLD);
        kit.setShowHp(true);
        kit.setNaturalRegen(false);
        kit.setHungerLocked(true);
        kit.setUndying(true);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);
        kit.setArenaShape("CIRCLE");
        kit.setIsolationRadius(13);
        kit.setBarrierEnabled(false);
        kit.setFloorY(1);
        kit.setFloorThickness(3);
        kit.setVoidEliminationEnabled(true);
        kit.setVoidY(-3.0);

        kit.setArmor(new ItemStack[4]);
        kit.setItems(new ItemStack[36]);
        kit.setOffHand(null);

        return kit;
    }

    public Kit createComboKit() {
        Kit kit = new Kit("COMBO");
        kit.setDisplayName("COMBO");
        kit.setIcon(Material.PUFFERFISH);
        kit.setColor(NamedTextColor.DARK_PURPLE);
        kit.setShowHp(true);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                ench(Material.DIAMOND_HELMET, e(Enchantment.PROTECTION, 5), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_CHESTPLATE, e(Enchantment.PROTECTION, 5), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_LEGGINGS, e(Enchantment.PROTECTION, 5), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_BOOTS, e(Enchantment.PROTECTION, 5), e(Enchantment.UNBREAKING, 3), e(Enchantment.FEATHER_FALLING, 4))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.DIAMOND_SWORD, e(Enchantment.SHARPNESS, 2));
        items[1] = item(Material.ENCHANTED_GOLDEN_APPLE, 32);
        items[2] = comboWeaknessPotion();
        items[3] = comboWeaknessPotion();
        items[4] = item(Material.ENDER_PEARL, 5);
        items[5] = ench(Material.DIAMOND_HELMET, e(Enchantment.PROTECTION, 5), e(Enchantment.UNBREAKING, 3));
        items[6] = ench(Material.DIAMOND_CHESTPLATE, e(Enchantment.PROTECTION, 5), e(Enchantment.UNBREAKING, 3));
        items[7] = ench(Material.DIAMOND_LEGGINGS, e(Enchantment.PROTECTION, 5), e(Enchantment.UNBREAKING, 3));
        items[8] = ench(Material.DIAMOND_BOOTS, e(Enchantment.PROTECTION, 5), e(Enchantment.UNBREAKING, 3), e(Enchantment.FEATHER_FALLING, 4));
        kit.setItems(items);
        kit.setOffHand(null);

        return kit;
    }

    public Kit createBoxingKit() {
        Kit kit = new Kit("BOXING");
        kit.setDisplayName("복싱");
        kit.setIcon(Material.DIAMOND_CHESTPLATE);
        kit.setColor(NamedTextColor.YELLOW);
        kit.setShowHp(true);
        kit.setNaturalRegen(false);
        kit.setHungerLocked(true);
        kit.setUndying(true);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[4]);

        ItemStack[] items = new ItemStack[36];
        items[0] = item(Material.DIAMOND_SWORD);
        kit.setItems(items);
        kit.setOffHand(null);

        return kit;
    }

    public Kit createClassicKit() {
        Kit kit = new Kit("CLASSIC");
        kit.setDisplayName("클래식");
        kit.setIcon(Material.FISHING_ROD);
        kit.setColor(NamedTextColor.WHITE);
        kit.setShowHp(true);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                ench(Material.IRON_HELMET, e(Enchantment.PROTECTION, 2)),
                ench(Material.IRON_CHESTPLATE, e(Enchantment.PROTECTION, 2)),
                ench(Material.IRON_LEGGINGS, e(Enchantment.PROTECTION, 2)),
                ench(Material.IRON_BOOTS, e(Enchantment.PROTECTION, 2))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = item(Material.IRON_SWORD);
        items[1] = item(Material.FISHING_ROD);
        items[2] = item(Material.BOW);
        items[9] = item(Material.ARROW, 5);
        kit.setItems(items);
        kit.setOffHand(null);

        return kit;
    }

    public Kit createSwordKit() {
        Kit kit = new Kit("SWORD");
        kit.setDisplayName("소드");
        kit.setIcon(Material.DIAMOND_SWORD);
        kit.setColor(NamedTextColor.AQUA);
        kit.setShowHp(true);
        kit.setNaturalRegen(false);
        kit.setHungerLocked(true);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                ench(Material.DIAMOND_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_LEGGINGS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.DIAMOND_SWORD, e(Enchantment.UNBREAKING, 3));
        kit.setItems(items);
        kit.setOffHand(null);

        return kit;
    }

    public Kit createAxeKit() {
        Kit kit = new Kit("AXE");
        kit.setDisplayName("도끼");
        kit.setIcon(Material.DIAMOND_AXE);
        kit.setColor(NamedTextColor.RED);
        kit.setShowHp(false);
        kit.setNaturalRegen(false);
        kit.setHungerLocked(true);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                item(Material.DIAMOND_HELMET), item(Material.DIAMOND_CHESTPLATE),
                item(Material.DIAMOND_LEGGINGS), item(Material.DIAMOND_BOOTS)
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = item(Material.DIAMOND_SWORD);
        items[1] = item(Material.DIAMOND_AXE);
        items[2] = item(Material.BOW);
        items[3] = item(Material.CROSSBOW);
        items[8] = item(Material.ARROW, 6);
        kit.setItems(items);

        kit.setOffHand(item(Material.SHIELD));
        return kit;
    }

    public Kit createDPotKit() {
        Kit kit = new Kit("DPOT");
        kit.setDisplayName("DPOT");
        kit.setIcon(Material.SPLASH_POTION);
        kit.setColor(NamedTextColor.LIGHT_PURPLE);
        kit.setShowHp(false);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                ench(Material.DIAMOND_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_LEGGINGS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.DIAMOND_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.SWEEPING_EDGE, 3), e(Enchantment.UNBREAKING, 3));
        for (int i = 1; i <= 8; i++) items[i] = splash(PotionType.STRONG_HEALING);

        for (int i = 9; i <= 14; i++) items[i] = splash(PotionType.STRONG_HEALING);
        items[15] = splash(PotionType.STRONG_SWIFTNESS);
        items[16] = splash(PotionType.STRONG_STRENGTH);
        items[17] = splash(PotionType.REGENERATION);

        for (int i = 18; i <= 23; i++) items[i] = splash(PotionType.STRONG_HEALING);
        items[24] = splash(PotionType.STRONG_SWIFTNESS);
        items[25] = splash(PotionType.STRONG_STRENGTH);
        items[26] = splash(PotionType.REGENERATION);

        for (int i = 27; i <= 32; i++) items[i] = splash(PotionType.STRONG_HEALING);
        items[33] = splash(PotionType.STRONG_SWIFTNESS);
        items[34] = splash(PotionType.STRONG_STRENGTH);
        items[35] = splash(PotionType.REGENERATION);

        kit.setItems(items);
        kit.setOffHand(item(Material.COOKED_BEEF, 5));

        return kit;
    }

    public Kit createNPotKit() {
        Kit kit = new Kit("NPOT");
        kit.setDisplayName("NPOT");
        kit.setIcon(Material.NETHERITE_CHESTPLATE);
        kit.setColor(NamedTextColor.DARK_PURPLE);
        kit.setShowHp(false);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                ench(Material.NETHERITE_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)),
                ench(Material.NETHERITE_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)),
                ench(Material.NETHERITE_LEGGINGS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)),
                ench(Material.NETHERITE_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.NETHERITE_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.SWEEPING_EDGE, 3), e(Enchantment.UNBREAKING, 3));
        for (int i = 1; i <= 5; i++) items[i] = splash(PotionType.STRONG_HEALING);
        items[6] = splash(PotionType.STRONG_STRENGTH);
        items[7] = splash(PotionType.STRONG_SWIFTNESS);
        items[8] = item(Material.TOTEM_OF_UNDYING);

        for (int i = 9; i <= 13; i++) items[i] = splash(PotionType.STRONG_HEALING);
        for (int i = 14; i <= 17; i++) items[i] = splash(PotionType.STRONG_STRENGTH);
        for (int i = 18; i <= 22; i++) items[i] = splash(PotionType.STRONG_HEALING);
        for (int i = 23; i <= 26; i++) items[i] = splash(PotionType.STRONG_SWIFTNESS);
        for (int i = 27; i <= 33; i++) items[i] = splash(PotionType.STRONG_HEALING);
        items[34] = item(Material.EXPERIENCE_BOTTLE, 64);
        items[35] = item(Material.TOTEM_OF_UNDYING);
        kit.setItems(items);
        kit.setOffHand(item(Material.GOLDEN_APPLE, 64));

        return kit;
    }

    public Kit createUHCKit() {
        Kit kit = new Kit("UHC");
        kit.setDisplayName("UHC");
        kit.setIcon(Material.GOLDEN_APPLE);
        kit.setColor(NamedTextColor.GOLD);
        kit.setShowHp(false);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(true);
        kit.setRequiresIsolation(true);

        kit.setArmor(new ItemStack[]{
                ench(Material.DIAMOND_HELMET, e(Enchantment.PROTECTION, 3)),
                ench(Material.DIAMOND_CHESTPLATE, e(Enchantment.PROTECTION, 2)),
                ench(Material.DIAMOND_LEGGINGS, e(Enchantment.PROTECTION, 2)),
                ench(Material.DIAMOND_BOOTS, e(Enchantment.PROTECTION, 3))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.DIAMOND_SWORD, e(Enchantment.SHARPNESS, 3));
        items[1] = ench(Material.DIAMOND_AXE, e(Enchantment.EFFICIENCY, 3));
        items[2] = item(Material.GOLDEN_APPLE, 8);
        items[3] = goldenHead(2);
        items[4] = item(Material.OAK_PLANKS, 64);
        items[5] = item(Material.WATER_BUCKET);
        items[6] = item(Material.LAVA_BUCKET);
        items[7] = chargedCrossbow(e(Enchantment.PIERCING, 1));
        items[8] = item(Material.COBWEB, 8);

        items[12] = item(Material.WATER_BUCKET);
        items[13] = item(Material.WATER_BUCKET);
        items[14] = item(Material.WATER_BUCKET);
        items[17] = item(Material.ARROW, 10);
        items[22] = item(Material.LAVA_BUCKET);
        items[26] = ench(Material.BOW, e(Enchantment.POWER, 1));
        items[31] = ench(Material.DIAMOND_PICKAXE, e(Enchantment.EFFICIENCY, 3));
        items[35] = item(Material.OAK_PLANKS, 64);
        kit.setItems(items);
        kit.setOffHand(item(Material.SHIELD));

        return kit;
    }

    public Kit createSMPKit() {
        Kit kit = new Kit("SMP");
        kit.setDisplayName("SMP");
        kit.setIcon(Material.SHIELD);
        kit.setColor(NamedTextColor.GREEN);
        kit.setShowHp(true);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                ench(Material.NETHERITE_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.RESPIRATION, 3), e(Enchantment.AQUA_AFFINITY, 1)),
                ench(Material.NETHERITE_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)),
                ench(Material.NETHERITE_LEGGINGS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.SWIFT_SNEAK, 3)),
                ench(Material.NETHERITE_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.FEATHER_FALLING, 4), e(Enchantment.SOUL_SPEED, 3), e(Enchantment.DEPTH_STRIDER, 3))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.NETHERITE_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.SWEEPING_EDGE, 3), e(Enchantment.FIRE_ASPECT, 2), e(Enchantment.KNOCKBACK, 1), e(Enchantment.UNBREAKING, 3));
        items[1] = item(Material.ENDER_PEARL, 16);
        items[2] = item(Material.GOLDEN_APPLE, 64);
        items[3] = ench(Material.NETHERITE_AXE, e(Enchantment.SHARPNESS, 5), e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3));
        items[4] = item(Material.EXPERIENCE_BOTTLE, 64);
        items[5] = splash(PotionType.STRONG_STRENGTH);
        items[6] = splash(PotionType.STRONG_SWIFTNESS);
        items[7] = splash(PotionType.LONG_FIRE_RESISTANCE);
        items[8] = item(Material.TOTEM_OF_UNDYING);

        for (int i = 9; i <= 17; i++) items[i] = splash(PotionType.STRONG_STRENGTH);
        for (int i = 18; i <= 26; i++) items[i] = splash(PotionType.STRONG_SWIFTNESS);
        items[27] = ench(Material.NETHERITE_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.SWEEPING_EDGE, 3), e(Enchantment.FIRE_ASPECT, 2), e(Enchantment.UNBREAKING, 3));
        items[28] = item(Material.ENDER_PEARL, 16);
        items[29] = item(Material.GOLDEN_APPLE, 64);
        items[30] = splash(PotionType.STRONG_STRENGTH);
        items[31] = splash(PotionType.STRONG_STRENGTH);
        items[32] = splash(PotionType.STRONG_SWIFTNESS);
        items[33] = splash(PotionType.STRONG_SWIFTNESS);
        items[34] = splash(PotionType.LONG_FIRE_RESISTANCE);
        items[35] = splash(PotionType.LONG_FIRE_RESISTANCE);
        kit.setItems(items);
        kit.setOffHand(ench(Material.SHIELD, e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)));

        return kit;
    }

    public Kit createMaceKit() {
        Kit kit = new Kit("MACE");
        kit.setDisplayName("MACE");
        kit.setIcon(Material.MACE);
        kit.setColor(NamedTextColor.YELLOW);
        kit.setShowHp(true);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                ench(Material.NETHERITE_HELMET, e(Enchantment.PROTECTION, 4)),
                ench(Material.NETHERITE_CHESTPLATE, e(Enchantment.PROTECTION, 4)),
                ench(Material.NETHERITE_LEGGINGS, e(Enchantment.PROTECTION, 4)),
                ench(Material.NETHERITE_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.FEATHER_FALLING, 4))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.NETHERITE_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.UNBREAKING, 3));
        items[1] = ench(Material.NETHERITE_AXE, e(Enchantment.SHARPNESS, 5), e(Enchantment.UNBREAKING, 3));
        items[2] = item(Material.ENDER_PEARL, 16);
        items[3] = item(Material.GOLDEN_APPLE, 64);
        items[4] = item(Material.WIND_CHARGE, 64);
        items[5] = item(Material.ELYTRA);
        items[6] = ench(Material.MACE, e(Enchantment.BREACH, 4), e(Enchantment.UNBREAKING, 3));
        items[7] = ench(Material.MACE, e(Enchantment.WIND_BURST, 1), e(Enchantment.DENSITY, 5), e(Enchantment.UNBREAKING, 3));
        items[8] = ench(Material.SHIELD, e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1));

        items[9] = item(Material.WIND_CHARGE, 64);
        for (int i = 10; i <= 16; i++) items[i] = splash(PotionType.STRONG_STRENGTH);
        items[17] = potionShulkerBox();
        items[18] = item(Material.ENDER_PEARL, 16);
        for (int i = 19; i <= 25; i++) items[i] = splash(PotionType.STRONG_SWIFTNESS);
        items[26] = item(Material.GOLDEN_APPLE, 64);
        items[27] = item(Material.ENDER_PEARL, 16);
        for (int i = 28; i <= 31; i++) items[i] = splash(PotionType.STRONG_STRENGTH);
        for (int i = 32; i <= 34; i++) items[i] = splash(PotionType.STRONG_SWIFTNESS);
        items[35] = item(Material.TOTEM_OF_UNDYING);
        kit.setItems(items);
        kit.setOffHand(item(Material.TOTEM_OF_UNDYING));

        return kit;
    }

    public Kit createVanillaKit() {
        Kit kit = new Kit("VANILLA");
        kit.setDisplayName("바닐라");
        kit.setIcon(Material.END_CRYSTAL);
        kit.setColor(NamedTextColor.DARK_AQUA);
        kit.setShowHp(true);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(true);
        kit.setRequiresIsolation(true);

        kit.setArmor(new ItemStack[]{
                ench(Material.NETHERITE_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.RESPIRATION, 3), e(Enchantment.AQUA_AFFINITY, 1)),
                ench(Material.NETHERITE_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)),
                ench(Material.NETHERITE_LEGGINGS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.SWIFT_SNEAK, 3)),
                ench(Material.NETHERITE_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.FEATHER_FALLING, 4), e(Enchantment.SOUL_SPEED, 3), e(Enchantment.DEPTH_STRIDER, 3))
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.NETHERITE_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.SWEEPING_EDGE, 3), e(Enchantment.KNOCKBACK, 1), e(Enchantment.UNBREAKING, 3));
        items[1] = item(Material.ENDER_PEARL, 16);
        items[2] = item(Material.GOLDEN_APPLE, 64);
        items[3] = item(Material.OBSIDIAN, 64);
        items[4] = item(Material.END_CRYSTAL, 64);
        items[5] = item(Material.RESPAWN_ANCHOR, 64);
        items[6] = item(Material.GLOWSTONE, 64);
        items[7] = chargedSlowFallingCrossbow();
        items[8] = item(Material.TOTEM_OF_UNDYING);

        items[9] = item(Material.ENDER_PEARL, 16);
        items[10] = item(Material.ENDER_PEARL, 16);
        for (int i = 11; i <= 16; i++) items[i] = item(Material.TOTEM_OF_UNDYING);
        items[17] = ench(Material.NETHERITE_AXE, e(Enchantment.SHARPNESS, 5), e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3));
        items[18] = item(Material.ENDER_PEARL, 16);
        items[19] = item(Material.ENDER_PEARL, 16);
        for (int i = 20; i <= 25; i++) items[i] = item(Material.TOTEM_OF_UNDYING);
        items[26] = ench(Material.NETHERITE_PICKAXE, e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3));
        items[27] = item(Material.ENDER_PEARL, 16);
        items[28] = item(Material.ENDER_PEARL, 16);
        items[29] = item(Material.GOLDEN_APPLE, 64);
        items[30] = item(Material.OBSIDIAN, 64);
        items[31] = item(Material.END_CRYSTAL, 64);
        items[32] = item(Material.EXPERIENCE_BOTTLE, 64);
        items[33] = item(Material.EXPERIENCE_BOTTLE, 64);
        items[34] = tippedArrow(PotionType.SLOW_FALLING, 64);
        items[35] = ench(Material.SHIELD, e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1));

        kit.setItems(items);
        kit.setOffHand(item(Material.TOTEM_OF_UNDYING));

        return kit;
    }

    /** 이전 이름(크리스탈) 호환용. 새 코드는 {@link #createVanillaKit()} 를 쓴다. */
    @Deprecated
    public Kit createCrystalKit() {
        return createVanillaKit();
    }

    public Kit createBowKit() {
        Kit kit = new Kit("BOW");
        kit.setDisplayName("BOW");
        kit.setIcon(Material.BOW);
        kit.setColor(NamedTextColor.GREEN);
        kit.setShowHp(true);
        kit.setNaturalRegen(false);
        kit.setHungerLocked(true);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(false);

        kit.setArmor(new ItemStack[]{
                item(Material.CHAINMAIL_HELMET),
                item(Material.CHAINMAIL_CHESTPLATE),
                item(Material.CHAINMAIL_LEGGINGS),
                item(Material.CHAINMAIL_BOOTS)
        });

        ItemStack[] items = new ItemStack[36];
        items[0] = ench(Material.BOW, e(Enchantment.INFINITY, 1), e(Enchantment.PUNCH, 1));
        items[1] = item(Material.ENDER_PEARL, 1);
        items[8] = item(Material.ARROW, 1);
        kit.setItems(items);
        kit.setOffHand(null);

        return kit;
    }

    public Kit createUnderwaterKit() {
        Kit kit = new Kit("UNDERWATER");
        kit.setDisplayName("수중전");
        kit.setIcon(Material.WATER_BUCKET);
        kit.setColor(NamedTextColor.AQUA);
        kit.setShowHp(true);
        kit.setNaturalRegen(true);
        kit.setHungerLocked(false);
        kit.setMapDamaging(false);
        kit.setRequiresIsolation(true);
        kit.setUnderwater(true);
        kit.setArenaShape("SQUARE");
        kit.setIsolationRadius(25); // 50x50x50 수중 아레나 (6면 배리어 밀폐)
        kit.setBarrierEnabled(true);
        kit.setFloorY(10);
        kit.setFloorThickness(1);

        kit.setArmor(new ItemStack[]{
                ench(Material.TURTLE_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.RESPIRATION, 3), e(Enchantment.AQUA_AFFINITY, 1)),
                ench(Material.DIAMOND_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_LEGGINGS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3)),
                ench(Material.DIAMOND_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.DEPTH_STRIDER, 3))
        });

        ItemStack[] items = new ItemStack[36];
        // 핫바 (Hotbar: slots 0 ~ 8)
        items[0] = ench(Material.DIAMOND_SWORD, e(Enchantment.SHARPNESS, 4), e(Enchantment.SWEEPING_EDGE, 3), e(Enchantment.UNBREAKING, 3));
        items[1] = ench(Material.TRIDENT, e(Enchantment.RIPTIDE, 3), e(Enchantment.IMPALING, 5), e(Enchantment.UNBREAKING, 3));
        items[2] = ench(Material.TRIDENT, e(Enchantment.LOYALTY, 3), e(Enchantment.IMPALING, 5), e(Enchantment.UNBREAKING, 3));
        items[3] = ench(Material.DIAMOND_AXE, e(Enchantment.SHARPNESS, 3), e(Enchantment.UNBREAKING, 3));
        items[4] = item(Material.GOLDEN_APPLE, 16);
        items[5] = item(Material.ENDER_PEARL, 8);
        items[6] = drinkPotion(PotionType.STRONG_STRENGTH);
        items[7] = drinkPotion(PotionType.STRONG_HEALING);
        items[8] = item(Material.COOKED_SALMON, 32);

        // 인벤토리 1번 줄 (수중 허공에서도 확실하게 마실 수 있는 회복/버프 물약)
        items[9] = drinkPotion(PotionType.STRONG_STRENGTH);
        items[10] = drinkPotion(PotionType.STRONG_REGENERATION);
        items[11] = drinkPotion(PotionType.STRONG_HEALING);
        items[12] = drinkPotion(PotionType.STRONG_HEALING);
        items[13] = drinkPotion(PotionType.STRONG_HEALING);

        kit.setItems(items);
        kit.setOffHand(ench(Material.SHIELD, e(Enchantment.UNBREAKING, 3)));

        return kit;
    }

    private static ItemStack comboWeaknessPotion() {
        ItemStack it = ItemStack.of(Material.POTION);
        it.editMeta(PotionMeta.class, pm -> {
            pm.displayName(com.meteus.util.Text.mini("<light_purple>나약함의 물약</light_purple>"));
            pm.addCustomEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.WEAKNESS, 90 * 20, 0), true);
            pm.addCustomEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH, 300 * 20, 0), true);
            pm.addCustomEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SPEED, 300 * 20, 1), true);
            pm.setColor(org.bukkit.Color.fromRGB(72, 61, 139));
        });
        return it;
    }

    public static ItemStack vanillaShulkerBox() {
        ItemStack box = ItemStack.of(Material.PURPLE_SHULKER_BOX);
        box.editMeta(BlockStateMeta.class, bsm -> {
            if (bsm.getBlockState() instanceof ShulkerBox shulker) {
                Inventory inv = shulker.getInventory();
                inv.setItem(0, ench(Material.NETHERITE_HELMET, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.RESPIRATION, 3), e(Enchantment.AQUA_AFFINITY, 1)));
                inv.setItem(1, ench(Material.NETHERITE_CHESTPLATE, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)));
                inv.setItem(2, ench(Material.NETHERITE_LEGGINGS, e(Enchantment.BLAST_PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)));
                inv.setItem(3, ench(Material.NETHERITE_BOOTS, e(Enchantment.PROTECTION, 4), e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1), e(Enchantment.FEATHER_FALLING, 4), e(Enchantment.DEPTH_STRIDER, 3), e(Enchantment.SOUL_SPEED, 3)));
                inv.setItem(4, ench(Material.ELYTRA, e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)));
                inv.setItem(5, ench(Material.SHIELD, e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1)));
                inv.setItem(6, ench(Material.TRIDENT, e(Enchantment.RIPTIDE, 3), e(Enchantment.IMPALING, 5), e(Enchantment.UNBREAKING, 3)));
                inv.setItem(7, ench(Material.BOW, e(Enchantment.POWER, 5), e(Enchantment.FLAME, 1), e(Enchantment.PUNCH, 2), e(Enchantment.INFINITY, 1), e(Enchantment.UNBREAKING, 3)));
                inv.setItem(8, item(Material.FIREWORK_ROCKET, 64));

                inv.setItem(9, ench(Material.NETHERITE_SWORD, e(Enchantment.SHARPNESS, 5), e(Enchantment.UNBREAKING, 3), e(Enchantment.SWEEPING_EDGE, 3), e(Enchantment.KNOCKBACK, 1)));
                inv.setItem(10, ench(Material.NETHERITE_AXE, e(Enchantment.SHARPNESS, 5), e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3)));
                inv.setItem(11, ench(Material.NETHERITE_PICKAXE, e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3), e(Enchantment.FORTUNE, 3)));
                inv.setItem(12, ench(Material.NETHERITE_SHOVEL, e(Enchantment.EFFICIENCY, 5), e(Enchantment.UNBREAKING, 3)));
                inv.setItem(13, ench(Material.MACE, e(Enchantment.DENSITY, 5), e(Enchantment.UNBREAKING, 3)));
                inv.setItem(14, splash(PotionType.STRONG_SWIFTNESS));
                inv.setItem(15, splash(PotionType.STRONG_STRENGTH));
                inv.setItem(16, item(Material.TOTEM_OF_UNDYING));
                inv.setItem(17, item(Material.TOTEM_OF_UNDYING));

                inv.setItem(18, item(Material.TOTEM_OF_UNDYING));
                inv.setItem(19, item(Material.TOTEM_OF_UNDYING));
                inv.setItem(20, item(Material.TOTEM_OF_UNDYING));
                inv.setItem(21, item(Material.TOTEM_OF_UNDYING));
                inv.setItem(22, item(Material.ENDER_PEARL, 16));
                inv.setItem(23, item(Material.ENDER_PEARL, 16));
                inv.setItem(24, item(Material.GOLDEN_APPLE, 64));
                inv.setItem(25, item(Material.EXPERIENCE_BOTTLE, 64));
                inv.setItem(26, item(Material.ARROW, 64));

                shulker.update();
                bsm.setBlockState(shulker);
            }
            bsm.displayName(com.meteus.util.Text.mini("<light_purple><bold>백업 셜커 상자</bold></light_purple>"));
        });
        return box;
    }

    private record Ench(Enchantment ench, int level) {}
    private static Ench e(Enchantment ench, int level) { return new Ench(ench, level); }

    private static ItemStack item(Material m) { return ItemStack.of(m); }
    private static ItemStack item(Material m, int amount) { return ItemStack.of(m, amount); }

    private static ItemStack ench(Material m, Ench... enchants) {
        ItemStack it = ItemStack.of(m);
        it.editMeta(meta -> {
            if (enchants.length > 0) {
                for (Ench e : enchants) meta.addEnchant(e.ench(), e.level(), true);
            }
        });
        return it;
    }

    private static ItemStack splash(PotionType type) {
        ItemStack it = ItemStack.of(Material.SPLASH_POTION);
        it.editMeta(PotionMeta.class, pm -> pm.setBasePotionType(type));
        return it;
    }

    private static ItemStack drinkPotion(PotionType type) {
        ItemStack it = ItemStack.of(Material.POTION);
        it.editMeta(PotionMeta.class, pm -> pm.setBasePotionType(type));
        return it;
    }

    private static ItemStack tippedArrow(PotionType type, int amount) {
        ItemStack it = ItemStack.of(Material.TIPPED_ARROW, amount);
        it.editMeta(PotionMeta.class, pm -> pm.setBasePotionType(type));
        return it;
    }

    private static ItemStack chargedSlowFallingCrossbow() {
        ItemStack arrow = tippedArrow(PotionType.SLOW_FALLING, 1);
        ItemStack cb = ench(Material.CROSSBOW,
                e(Enchantment.MULTISHOT, 1), e(Enchantment.QUICK_CHARGE, 3),
                e(Enchantment.UNBREAKING, 3), e(Enchantment.MENDING, 1));
        cb.editMeta(CrossbowMeta.class, cm -> {
            cm.addChargedProjectile(arrow);
            cm.addChargedProjectile(arrow);
            cm.addChargedProjectile(arrow);
        });
        return cb;
    }

    private static ItemStack chargedCrossbow(Ench... enchants) {
        ItemStack cb = ench(Material.CROSSBOW, enchants);
        cb.editMeta(CrossbowMeta.class, cm -> cm.addChargedProjectile(ItemStack.of(Material.ARROW)));
        return cb;
    }

    private static ItemStack goldenHead(int amount) {
        ItemStack head = ItemStack.of(Material.PLAYER_HEAD, amount);
        head.editMeta(SkullMeta.class, sm -> {
            sm.displayName(com.meteus.util.Text.mini("<gold><bold>골든 헤드</bold></gold>"));
            sm.lore(List.of(
                    com.meteus.util.Text.mini("<gray>우클릭 시 즉시 섭취합니다.</gray>"),
                    com.meteus.util.Text.mini("<dark_gray>›</dark_gray> <red>재생 II</red> <gray>(5초)</gray>"),
                    com.meteus.util.Text.mini("<dark_gray>›</dark_gray> <yellow>흡수 I</yellow> <gray>(2분)</gray>"),
                    com.meteus.util.Text.mini("<dark_gray>›</dark_gray> <gray>재사용 대기시간: <yellow>10초</yellow></gray>")
            ));
            sm.getPersistentDataContainer().set(new org.bukkit.NamespacedKey("meteus", "golden_head"), org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            try {
                com.destroystokyo.paper.profile.PlayerProfile profile = Bukkit.createProfile(java.util.UUID.randomUUID());
                profile.setProperty(new com.destroystokyo.paper.profile.ProfileProperty("textures", "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYmM4ZWY0MzM5ODFkNzE1MWQ3YTAxNWQ4MmE1YWRlYTYxM2VlMmVmZjkyYzQxOTg2YTBmYTQzMzg3NDU5NTI3In19fQ=="));
                sm.setPlayerProfile(profile);
            } catch (Throwable ignored) {}
        });
        return head;
    }

    private static ItemStack potionShulkerBox() {
        ItemStack box = ItemStack.of(Material.YELLOW_SHULKER_BOX);
        box.editMeta(BlockStateMeta.class, bsm -> {
            if (bsm.getBlockState() instanceof ShulkerBox shulker) {
                Inventory inv = shulker.getInventory();
                for (int i = 0; i < 14; i++) {
                    inv.setItem(i, splash(PotionType.STRONG_SWIFTNESS));
                }
                for (int i = 14; i < 27; i++) {
                    inv.setItem(i, splash(PotionType.STRONG_STRENGTH));
                }
                shulker.update();
                bsm.setBlockState(shulker);
            }
            bsm.displayName(com.meteus.util.Text.mini("<yellow><bold>포션 셜커 상자</bold></yellow>"));
            bsm.lore(List.of(
                    com.meteus.util.Text.mini("<gray>신속 II x14</gray>"),
                    com.meteus.util.Text.mini("<gray>힘 II x13</gray>")
            ));
        });
        return box;
    }
}
