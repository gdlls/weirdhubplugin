package com.meteus.gui;

import com.meteus.kit.Kit;
import com.meteus.listener.ChatPromptListener;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.List;

public final class KitAdminEditMenu extends Menu {

    private final GuiServices g;
    private final Player player;
    private final Kit kit;

    // ===== 슬롯 레이아웃 (6행 54슬롯) =====
    // Row 0 (0-8):   border
    // Row 1 (9-17):  IDENTITY: 9=섹션, 10=Info, 12=Icon, 14=Name, 16=Color
    // Row 2 (18-26): CONTENTS: 18=섹션, 19=EditInv (Shift+RClick 저장), 22=Offhand
    // Row 3 (27-35): COMBAT:    27=섹션, 28=Undying, 30=MapDmg, 32=HP, 34=VoidToggle
    // Row 4 (36-44): ARENA:     36=섹션, 37=Isol, 39=Shape, 41=Radius, 43=Barrier
    // Row 5 (45-53): ARENA+VOID+ACTIONS: 45=섹션, 46=FloorY, 47=FloorThickness, 49=VoidY입력, 51=VoidY현재, 52=Delete, 53=Back
    private static final int SLOT_INFO = 10;
    private static final int SLOT_SET_ICON = 12;
    private static final int SLOT_SET_NAME = 14;
    private static final int SLOT_SET_COLOR = 16;

    private static final int SLOT_EDIT_INV = 19;
    private static final int SLOT_OFFHAND_INFO = 22;
    private static final int SLOT_GLOBAL_LAYOUT = 24;

    private static final int SLOT_UNDYING = 28;
    private static final int SLOT_NATURAL_REGEN = 29;
    private static final int SLOT_HUNGER_LOCK = 30;
    private static final int SLOT_HP_TAG = 31;
    private static final int SLOT_EXP_ABSORPTION = 32;
    private static final int SLOT_ATTRIBUTE_SWAP = 33;
    private static final int SLOT_SHIELD_STUN = 34;
    private static final int SLOT_VOID_TOGGLE = 35;

    private static final int SLOT_ISOLATION = 37;
    private static final int SLOT_MAP_DMG = 38;
    private static final int SLOT_ARENA_SHAPE = 39;
    private static final int SLOT_ISOLATION_RADIUS = 41;
    private static final int SLOT_BARRIER = 43;
    private static final int SLOT_UNDERWATER = 44;

    private static final int SLOT_FLOOR_Y = 46;
    private static final int SLOT_FLOOR_THICKNESS = 47;
    private static final int SLOT_VOID_Y_INPUT = 49;
    private static final int SLOT_VOID_Y_HERE = 51;
    private static final int SLOT_DELETE = 52;
    private static final int SLOT_BACK = 53;

    public KitAdminEditMenu(GuiServices g, Player player, Kit kit) {
        this.g = g;
        this.player = player;
        this.kit = kit;
        this.inventory = Bukkit.createInventory(this, 54, Text.legacy("§8[ §c관리자: 킷 편집 - " + kit.id() + " §8]"));
        build();
    }

    private void build() {
        // 배경: 검정 유리
        ItemStack border = border();
        for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, border);

        // 섹션 헤더
        inventory.setItem(9, sectionHeader("§e§l킷 정보 (Identity)"));
        inventory.setItem(18, sectionHeader("§e§l킷 아이템 (Contents)"));
        inventory.setItem(27, sectionHeader("§e§l전투 규칙 (Combat)"));
        inventory.setItem(36, sectionHeader("§e§l격리 아레나 (Arena)"));
        inventory.setItem(45, sectionHeader("§e§l아레나 / 추락 / 액션"));

        // ===== Row 1: IDENTITY =====
        // 10: Info banner
        ItemStack info = ItemStack.of(kit.icon());
        info.editMeta(meta -> {
            meta.displayName(KitAdminMenu.kitIconName(kit.color(), kit.displayName(), kit.id()));
            int itemCnt = 0;
            for (ItemStack it : kit.items()) if (it != null) itemCnt++;
            int armorCnt = 0;
            for (ItemStack ar : kit.armor()) if (ar != null) armorCnt++;
            List<Component> lore = new ArrayList<>(Text.lore(
                    "§8§m                                 ",
                    "§7ID: §f" + kit.id(),
                    "§7색상: ",
                    "§7아이템: §e" + itemCnt + "개§7, 방어구: §e" + armorCnt + "개",
                    "§7오프핸드: §f" + (kit.offHand() != null ? kit.offHand().getType().name() : "없음"),
                    "§8§m                                 ",
                    "§6[전투]",
                    "§7  불사(대미지 무효): " + (kit.isUndying() ? "§aON" : "§cOFF"),
                    "§7  자연 재생: " + (kit.isNaturalRegen() ? "§aON" : "§cOFF"),
                    "§7  배고픔 고정: " + (kit.isHungerLocked() ? "§aON" : "§cOFF"),
                    "§7  HP 네임태그: " + (kit.isShowHp() ? "§aON" : "§cOFF"),
                    "§7  경험치 흡수: " + (kit.isExpAbsorption() ? "§aON (빠른 흡수)" : "§cOFF"),
                    "§7  속성스왑: " + (kit.isAttributeSwap() ? "§aON" : "§cOFF"),
                    "§7  방패스턴: " + (kit.isShieldStun() ? "§aON (파괴&기절)" : "§cOFF"),
                    "§7  Y좌표 추락 탈락: " + (kit.isVoidEliminationEnabled() ? "§aON" : "§cOFF") + " §7(Y:§e" + kit.voidY() + "§7)",
                    "§6[격리 아레나]",
                    "§7  격리 필요: " + (kit.requiresIsolation() ? "§a예" : "§c아니오"),
                    "§7  맵 파괴 허용: " + (kit.isMapDamaging() ? "§a예" : "§c아니오"),
                    "§7  모양: §e" + (kit.isCircle() ? "원형" : "사각형") + " §7/ 반경: §e" + kit.isolationRadius() + "m",
                    "§7  배리어: " + (kit.isBarrierEnabled() ? "§aON" : "§cOFF") + " §7/ 바닥Y: §e" + kit.floorY() + " §7/ 두께: §e" + kit.floorThickness() + "층",
                    "§7  수중 아레나: " + (kit.isUnderwater() ? "§bON (물 채움 + 6면 배리어)" : "§cOFF")
            ));
            lore.set(2, colorBadgeLine("§7색상: ", kit.color()));
            lore.add(2, coloredDisplayNameLine("§7표시 이름: ", kit.color(), kit.displayName()));
            meta.lore(lore);
        });
        inventory.setItem(SLOT_INFO, info);

        // 12: Set Icon
        inventory.setItem(SLOT_SET_ICON, makeItem(Material.ITEM_FRAME, "§b§l[ 🎨 아이콘 변경 ]",
                "§7주손(Main Hand)에 든 아이템 종류로",
                "§7킷 대표 아이콘을 변경합니다.",
                "",
                "§e▶ 클릭하여 변경"));

        // 14: Set Display Name
        ItemStack nameButton = makeItem(Material.NAME_TAG, "§e§l[ 🏷 표시 이름 변경 ]",
                "",
                "§e▶ 클릭 → 채팅으로 입력");
        nameButton.editMeta(meta -> {
            List<Component> lore = new ArrayList<>();
            lore.add(coloredDisplayNameLine("§7현재 표시 이름: ", kit.color(), kit.displayName()));
            if (meta.lore() != null) lore.addAll(meta.lore());
            meta.lore(lore);
        });
        inventory.setItem(SLOT_SET_NAME, nameButton);

        // 16: Set Color
        ItemStack colorButton = makeItem(Material.CYAN_DYE, "§d§l[ 🌈 색상 변경 ]",
                "",
                "§e▶ 클릭하여 색상 선택");
        colorButton.editMeta(meta -> {
            List<Component> lore = new ArrayList<>();
            lore.add(colorBadgeLine("§7현재 색상: ", kit.color()));
            if (meta.lore() != null) lore.addAll(meta.lore());
            meta.lore(lore);
        });
        inventory.setItem(SLOT_SET_COLOR, colorButton);

        // ===== Row 2: CONTENTS =====
        // 19: Edit Inventory
        inventory.setItem(SLOT_EDIT_INV, makeItem(Material.CHEST, "§a§l[ 📦 킷 인벤토리 관리 ]",
                "§7이 킷의 아이템/방어구/오프핸드를 관리합니다.",
                "",
                "§e▶ 클릭: 킷 인벤토리 직접 편집 GUI 열기",
                "§b▶ Shift + 우클릭: 내 인벤토리 내용으로 저장"));

        // 22: Offhand info
        ItemStack offhandItem = makeItem(Material.SHIELD, "§f§l[ 🛡 오프핸드 (표시) ]",
                "§7현재 오프핸드: §f" + (kit.offHand() != null ? kit.offHand().getType().name() : "없음"),
                "",
                "§7킷 인벤토리 편집기(슬롯 " + SLOT_EDIT_INV + ")에서 변경 가능");
        inventory.setItem(SLOT_OFFHAND_INFO, offhandItem);

        // 24: Global default layout editor
        inventory.setItem(SLOT_GLOBAL_LAYOUT, makeItem(Material.CRAFTING_TABLE, "§b§l[ 🧩 기본 배치 편집 (전체 공통) ]",
                "§7서버 전체 유저에게 적용되는 기본 슬롯 배치를 편집합니다.",
                "§7개인 커스터마이징을 하지 않은 유저에게 이 배치가 적용됩니다.",
                "",
                "§e▶ 클릭하여 전체 기본 배치 편집"));

        // ===== Row 3: COMBAT =====
        inventory.setItem(SLOT_UNDYING, makeItem(
                kit.isUndying() ? Material.TOTEM_OF_UNDYING : Material.GLASS,
                "§6§l[ 🛡 불사(대미지 무효) ]",
                "§7이 킷을 장착하면 대미지를 0으로 처리합니다.",
                "§7이벤트는 살려두므로 knockback/사운드/hurt 애니메이션은 정상.",
                "§7현재 상태: " + (kit.isUndying() ? "§a[ON - 불사]" : "§c[OFF - 피해 받음]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_NATURAL_REGEN, makeItem(
                kit.isNaturalRegen() ? Material.GLISTERING_MELON_SLICE : Material.MELON_SLICE,
                "§d§l[ 💖 자연 재생 (Natural Regen) ]",
                "§7포만감에 의한 체력 자연 회복 여부.",
                "§7OFF 시 골든애플/포션 등으로만 회복 가능.",
                "§7현재 상태: " + (kit.isNaturalRegen() ? "§a[ON - 자연 재생]" : "§c[OFF - 포만감 회복 차단]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_HUNGER_LOCK, makeItem(
                kit.isHungerLocked() ? Material.COOKED_BEEF : Material.ROTTEN_FLESH,
                "§6§l[ 🍖 배고픔 고정 (Hunger Lock) ]",
                "§7달리기/점프 등에 의한 배고픔 소모 여부.",
                "§7SWORD/AXE 등 음식 없는 킷은 배고픔이 고정됩니다.",
                "§7현재 상태: " + (kit.isHungerLocked() ? "§a[ON - 배고픔 고정]" : "§c[OFF - 배고픔 소모]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_HP_TAG, makeItem(
                kit.isShowHp() ? Material.REDSTONE : Material.GUNPOWDER,
                "§c§l[ 🏷 네임태그 HP 표시 ]",
                "§7PVP 중 네임태그 아래(BELOW_NAME)에 HP 표시 여부.",
                "§7현재 상태: " + (kit.isShowHp() ? "§a[ON]" : "§c[OFF]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_EXP_ABSORPTION, makeItem(
                kit.isExpAbsorption() ? Material.EXPERIENCE_BOTTLE : Material.GLASS_BOTTLE,
                "§a§l[ ✨ 경험치 흡수 (Fast EXP) ]",
                "§7경험치 구슬 및 경험치 병 흡수 여부.",
                "§7ON 시 경험치 병이 딜레이 없이 즉시 수선/흡수됩니다.",
                "§7현재 상태: " + (kit.isExpAbsorption() ? "§a[ON - 빠른 흡수]" : "§c[OFF - 흡수 차단]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_ATTRIBUTE_SWAP, makeItem(
                kit.isAttributeSwap() ? Material.NETHERITE_SWORD : Material.WOODEN_SWORD,
                "§b§l[ ⚡ 속성스왑 (Attribute Swap) ]",
                "§7무기 교체(스왑) 시 쿨다운 유지 및 속성 혼합 공격.",
                "§7도끼/검/철퇴 간 빠른 교체 콤보를 지원합니다.",
                "§7현재 상태: " + (kit.isAttributeSwap() ? "§a[ON - 속성스왑 허용]" : "§c[OFF - 바닐라 스왑]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_SHIELD_STUN, makeItem(
                kit.isShieldStun() ? Material.SHIELD : Material.STRUCTURE_VOID,
                "§6§l[ 🛡 방패스턴 (Shield Stun) ]",
                "§7도끼로 방패를 깰 때 즉각 후속타 및 상대 기절 기술.",
                "§7- 방패 100% 확정 파괴 (5초 무력화)",
                "§7- 공격자 쿨다운 즉시 완충 & 상대 무적시간 제거 (바로 타격)",
                "§7- 상대방 0.75초간 기절 (날 공격 못하게 차단)",
                "§7현재 상태: " + (kit.isShieldStun() ? "§a[ON - 방패스턴 활성]" : "§c[OFF - 일반 방패]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_VOID_TOGGLE, makeItem(
                kit.isVoidEliminationEnabled() ? Material.LAVA_BUCKET : Material.BUCKET,
                "§c§l[ 🌋 Y좌표 이하 추락 탈락 ]",
                "§7전투 중 Y좌표가 설정값 아래로 떨어지면 즉시 탈락.",
                "§7토글 + Y좌표 모두 설정되어야 작동.",
                "§7현재 상태: " + (kit.isVoidEliminationEnabled() ? "§a[ON]" : "§c[OFF]"),
                "§7현재 Y좌표: §e" + kit.voidY(),
                "",
                "§e▶ 클릭하여 토글"));

        // ===== Row 4: ARENA =====
        inventory.setItem(SLOT_ISOLATION, makeItem(
                kit.requiresIsolation() ? Material.OBSIDIAN : Material.GLASS,
                "§6§l[ 🔒 격리 아레나 필요 ]",
                "§7바닐라/UHC 등 격리 구역 필요 여부.",
                "§7현재 상태: " + (kit.requiresIsolation() ? "§a[필요함]" : "§c[불필요]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_MAP_DMG, makeItem(
                kit.isMapDamaging() ? Material.TNT : Material.BARRIER,
                "§c§l[ 💥 맵 파괴 허용 ]",
                "§7폭발/화염 등 맵 파괴 여부.",
                "§7현재 상태: " + (kit.isMapDamaging() ? "§a[허용됨]" : "§c[차단됨]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_ARENA_SHAPE, makeItem(
                kit.isCircle() ? Material.SLIME_BALL : Material.SMOOTH_STONE,
                "§a§l[ ⭕/⬛ 격리 구역 모양 ]",
                "§7독립 구역 형태: 원형 / 사각형.",
                "§7현재 모양: §e" + (kit.isCircle() ? "원형 (Circle ⭕)" : "사각형 (Square ⬛)"),
                "",
                "§e▶ 클릭하여 원형/사각형 토글"));

        inventory.setItem(SLOT_ISOLATION_RADIUS, makeItem(
                Material.BEACON,
                "§b§l[ 📐 격리 구역 반경 ]",
                "§7독립 구역의 반경(반지름) 크기 (블록 단위).",
                "§7현재: §e" + kit.isolationRadius() + "m §7(가로/세로 " + (kit.isolationRadius() * 2 + 1) + "m)",
                "",
                "§e▶ 클릭 → 채팅에 숫자 입력 (5~500)"));

        inventory.setItem(SLOT_BARRIER, makeItem(
                kit.isBarrierEnabled() ? Material.SHIELD : Material.STRUCTURE_VOID,
                "§9§l[ 🛡 배리어 벽 생성 ]",
                "§7독립 구역 외곽/천장 배리어 벽 생성 여부.",
                "§7현재 상태: " + (kit.isBarrierEnabled() ? "§a[ON]" : "§c[OFF]"),
                "",
                "§e▶ 클릭하여 토글"));

        inventory.setItem(SLOT_UNDERWATER, makeItem(
                kit.isUnderwater() ? Material.WATER_BUCKET : Material.BUCKET,
                "§b§l[ 🌊 수중 아레나 (Underwater) ]",
                "§7격리 구역 내부를 물로 채우고 6면을 배리어로 밀폐합니다.",
                "§7현재 상태: " + (kit.isUnderwater() ? "§a[ON - 수중전]" : "§c[OFF - 일반]"),
                "",
                "§e▶ 클릭하여 토글"));

        // ===== Row 5: ARENA cont + VOID + ACTIONS =====
        inventory.setItem(SLOT_FLOOR_Y, makeItem(
                Material.PAPER,
                "§b§l[ 📍 아레나 바닥 Y좌표 ]",
                "§7플랫폼(잔디 표면)이 위치할 Y좌표.",
                "§7낮을수록 맵이 아래로, 높을수록 위로 생성.",
                "§7현재 바닥Y: §e" + kit.floorY() + " §7(범위: -60 ~ 200)",
                "",
                "§e▶ 클릭 → 채팅에 숫자 입력"));

        inventory.setItem(SLOT_FLOOR_THICKNESS, makeItem(
                Material.STONE_BRICKS,
                "§d§l[ 🧱 플랫폼(바닥) 두께 ]",
                "§7잔디 표면 아래 stone 레이어 수.",
                "§7클수록 단단한 바닥, 작을수록 얇음.",
                "§7현재 두께: §e" + kit.floorThickness() + "층 §7(범위: 1 ~ 20)",
                "",
                "§e▶ 클릭 → 채팅에 숫자 입력"));

        inventory.setItem(SLOT_VOID_Y_INPUT, makeItem(
                Material.PAPER,
                "§c§l[ 📏 추락 탈락 Y좌표 입력 ]",
                "§7해당 Y좌표 아래로 떨어지면 탈락 처리.",
                "§7현재 설정값: §e" + kit.voidY() + " §7(범위: -256 ~ 320)",
                "",
                "§e▶ 클릭 → 채팅에 숫자 입력"));

        inventory.setItem(SLOT_VOID_Y_HERE, makeItem(
                Material.COMPASS,
                "§a§l[ 📍 내 현재 Y좌표로 설정 ]",
                "§7지금 서 있는 위치의 Y좌표로 즉시 설정.",
                "§7현재 설정값: §e" + kit.voidY(),
                "",
                "§e▶ 클릭 시 내 현재 Y좌표로 설정"));

        inventory.setItem(SLOT_DELETE, makeItem(
                Material.LAVA_BUCKET,
                "§4§l[ 🗑 킷 삭제 ]",
                "§c이 킷을 영구히 삭제합니다.",
                "",
                "§c▶ Shift + 우클릭으로 삭제"));

        inventory.setItem(SLOT_BACK, makeItem(Material.ARROW, "§c◀ 킷 목록으로 돌아가기"));
    }

    /** 설명 한 줄. 접두의 레거시 색만 해석하고 표시 이름은 글자로 남긴다. */
    public static Component displayNameLine(String legacyPrefix, String displayName) {
        return Text.legacy(legacyPrefix)
                .append(Component.text(displayName == null ? "" : displayName))
                .decoration(TextDecoration.ITALIC, false);
    }

    private static Component coloredDisplayNameLine(String legacyPrefix, net.kyori.adventure.text.format.NamedTextColor color, String displayName) {
        Component name = Component.text(displayName == null ? "" : displayName);
        if (color != null) name = name.color(color);
        return Text.legacy(legacyPrefix).append(name).decoration(TextDecoration.ITALIC, false);
    }

    private static Component colorBadgeLine(String legacyPrefix, net.kyori.adventure.text.format.NamedTextColor color) {
        String label = color != null ? color.toString() : "white";
        Component badge = Component.text(label);
        if (color != null) badge = badge.color(color);
        return Text.legacy(legacyPrefix).append(badge).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack makeItem(Material mat, String name, String... loreLines) {
        ItemStack item = ItemStack.of(mat);
        item.editMeta(meta -> {
            meta.displayName(Text.item(name));
            meta.lore(Text.lore(loreLines));
        });
        return item;
    }

    private ItemStack border() {
        ItemStack item = ItemStack.of(Material.BLACK_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item(" "));
            meta.setHideTooltip(true);
        });
        return item;
    }

    private ItemStack sectionHeader(String text) {
        ItemStack item = ItemStack.of(Material.ORANGE_STAINED_GLASS_PANE);
        item.editMeta(meta -> {
            meta.displayName(Text.item(text));
            meta.lore(Text.lore("§7섹션 헤더 (클릭 불가)"));
        });
        return item;
    }

    private boolean canStillEdit() {
        if (!player.isOnline()) return false;
        if (!player.isOp() && !player.hasPermission("meteus.admin")) return false;
        return g.kitRegistry().getKit(kit.id()) == kit;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (!player.isOp() && !player.hasPermission("meteus.admin")) {
            player.closeInventory();
            return;
        }
        if (event.getClickedInventory() != inventory) return;

        int slot = event.getRawSlot();
        PlayerInventory inv = player.getInventory();

        switch (slot) {
            // ===== Row 1: IDENTITY =====
            case SLOT_SET_ICON -> {
                Material mat = inv.getItemInMainHand().getType();
                if (mat == Material.AIR) mat = Material.STONE;
                kit.setIcon(mat);
                g.kitRegistry().saveKits();
                player.sendMessage("§a[!] 킷 아이콘이 " + mat.name() + "(으)로 변경되었습니다.");
                player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 1.2f);
                build();
            }
            case SLOT_SET_NAME -> {
                player.closeInventory();
                ChatPromptListener.prompt(player, "새로 적용할 킷의 표시 이름을 입력하세요:", name -> {
                    if (!canStillEdit()) return;
                    kit.setDisplayName(name);
                    g.kitRegistry().saveKits();
                    g.ffa().refreshDisplaysForKit(kit);
                    player.sendMessage("§a[!] 킷 표시 이름이 '" + name + "'(으)로 변경되었습니다.");
                    player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
                    new KitAdminEditMenu(g, player, kit).open(player);
                }, () -> {
                    if (canStillEdit()) new KitAdminEditMenu(g, player, kit).open(player);
                });
            }
            case SLOT_SET_COLOR -> new KitAdminColorMenu(g, player, kit).open(player);

            // ===== Row 2: CONTENTS =====
            case SLOT_EDIT_INV -> {
                if (event.isShiftClick() && event.isRightClick()) {
                    saveCurrentInventory();
                } else {
                    new KitAdminInventoryEditorMenu(g, player, kit).open(player);
                }
            }
            case SLOT_OFFHAND_INFO -> {
                player.sendMessage("§7킷 오프핸드는 §e킷 인벤토리 편집기§7(슬롯 " + SLOT_EDIT_INV + ")에서 변경할 수 있습니다.");
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1f);
            }
            case SLOT_GLOBAL_LAYOUT -> new KitCustomizeMenu(g, player, kit, true,
                    () -> new KitAdminEditMenu(g, player, kit).open(player)).open(player);

            // ===== Row 3: COMBAT =====
            case SLOT_UNDYING -> {
                kit.setUndying(!kit.isUndying());
                g.kitRegistry().saveKits();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_NATURAL_REGEN -> {
                kit.setNaturalRegen(!kit.isNaturalRegen());
                g.kitRegistry().saveKits();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_HUNGER_LOCK -> {
                kit.setHungerLocked(!kit.isHungerLocked());
                g.kitRegistry().saveKits();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_HP_TAG -> {
                kit.setShowHp(!kit.isShowHp());
                g.kitRegistry().saveKits();
                g.ffa().refreshDisplaysForKit(kit);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_EXP_ABSORPTION -> {
                kit.setExpAbsorption(!kit.isExpAbsorption());
                g.kitRegistry().saveKits();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_ATTRIBUTE_SWAP -> {
                kit.setAttributeSwap(!kit.isAttributeSwap());
                g.kitRegistry().saveKits();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_SHIELD_STUN -> {
                kit.setShieldStun(!kit.isShieldStun());
                g.kitRegistry().saveKits();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_VOID_TOGGLE -> {
                kit.setVoidEliminationEnabled(!kit.isVoidEliminationEnabled());
                g.kitRegistry().saveKits();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }

            // ===== Row 4: ARENA =====
            case SLOT_ISOLATION -> {
                kit.setRequiresIsolation(!kit.requiresIsolation());
                g.kitRegistry().saveKits();
                if (kit.requiresIsolation()) {
                    g.ffa().arena().prebuildForKit(kit);
                } else {
                    g.ffa().arena().dropKitPool(kit);
                }
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_MAP_DMG -> {
                kit.setMapDamaging(!kit.isMapDamaging());
                g.kitRegistry().saveKits();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_ARENA_SHAPE -> {
                kit.setArenaShape(kit.isCircle() ? "SQUARE" : "CIRCLE");
                g.kitRegistry().saveKits();
                g.ffa().arena().rebuildAllCellsForKit(kit);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_ISOLATION_RADIUS -> {
                player.closeInventory();
                ChatPromptListener.prompt(player, "§e격리 구역 반경 입력 (5 ~ 500):", input -> {
                    if (!canStillEdit()) return;
                    try {
                        int r = Integer.parseInt(input.trim());
                        if (r < 5 || r > 500) {
                            player.sendMessage("§c반경은 5 ~ 500 사이의 정수여야 합니다.");
                            new KitAdminEditMenu(g, player, kit).open(player);
                            return;
                        }
                        kit.setIsolationRadius(r);
                        g.kitRegistry().saveKits();
                        g.ffa().arena().rebuildAllCellsForKit(kit);
                        player.sendMessage("§a[!] 격리 구역 반경이 §e" + r + "m§a로 설정되었습니다.");
                        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                    } catch (NumberFormatException e) {
                        player.sendMessage("§c올바른 정수 형식을 입력해주세요.");
                    }
                    new KitAdminEditMenu(g, player, kit).open(player);
                }, () -> {
                    if (canStillEdit()) new KitAdminEditMenu(g, player, kit).open(player);
                });
            }
            case SLOT_BARRIER -> {
                kit.setBarrierEnabled(!kit.isBarrierEnabled());
                g.kitRegistry().saveKits();
                g.ffa().arena().rebuildAllCellsForKit(kit);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }
            case SLOT_UNDERWATER -> {
                kit.setUnderwater(!kit.isUnderwater());
                g.kitRegistry().saveKits();
                g.ffa().arena().rebuildAllCellsForKit(kit);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
                build();
            }

            // ===== Row 5: ARENA cont + VOID + ACTIONS =====
            case SLOT_FLOOR_Y -> {
                player.closeInventory();
                ChatPromptListener.prompt(player, "§e아레나 바닥 Y좌표 입력 (-60 ~ 200):", input -> {
                    if (!canStillEdit()) return;
                    try {
                        int y = Integer.parseInt(input.trim());
                        if (y < -60 || y > 200) {
                            player.sendMessage("§c바닥 Y좌표는 -60 ~ 200 사이의 정수여야 합니다.");
                            new KitAdminEditMenu(g, player, kit).open(player);
                            return;
                        }
                        kit.setFloorY(y);
                        g.kitRegistry().saveKits();
                        g.ffa().arena().rebuildAllCellsForKit(kit);
                        player.sendMessage("§a[!] 아레나 바닥Y가 §e" + y + "§a로 설정되었습니다.");
                        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                    } catch (NumberFormatException e) {
                        player.sendMessage("§c올바른 정수 형식을 입력해주세요.");
                    }
                    new KitAdminEditMenu(g, player, kit).open(player);
                }, () -> {
                    if (canStillEdit()) new KitAdminEditMenu(g, player, kit).open(player);
                });
            }
            case SLOT_FLOOR_THICKNESS -> {
                player.closeInventory();
                ChatPromptListener.prompt(player, "§e플랫폼(바닥) 두께 입력 (1 ~ 20):", input -> {
                    if (!canStillEdit()) return;
                    try {
                        int t = Integer.parseInt(input.trim());
                        if (t < 1 || t > 20) {
                            player.sendMessage("§c바닥 두께는 1 ~ 20 사이의 정수여야 합니다.");
                            new KitAdminEditMenu(g, player, kit).open(player);
                            return;
                        }
                        kit.setFloorThickness(t);
                        g.kitRegistry().saveKits();
                        g.ffa().arena().rebuildAllCellsForKit(kit);
                        player.sendMessage("§a[!] 바닥 두께가 §e" + t + "층§a으로 설정되었습니다.");
                        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                    } catch (NumberFormatException e) {
                        player.sendMessage("§c올바른 정수 형식을 입력해주세요.");
                    }
                    new KitAdminEditMenu(g, player, kit).open(player);
                }, () -> {
                    if (canStillEdit()) new KitAdminEditMenu(g, player, kit).open(player);
                });
            }
            case SLOT_VOID_Y_INPUT -> {
                player.closeInventory();
                ChatPromptListener.prompt(player, "§e추락 탈락 Y좌표 입력 (-256 ~ 320):", input -> {
                    if (!canStillEdit()) return;
                    try {
                        double y = Double.parseDouble(input.trim());
                        if (y < -256 || y > 320) {
                            player.sendMessage("§cY좌표는 -256 ~ 320 사이의 숫자여야 합니다.");
                            new KitAdminEditMenu(g, player, kit).open(player);
                            return;
                        }
                        kit.setVoidY(y);
                        g.kitRegistry().saveKits();
                        player.sendMessage("§a[!] 추락 탈락 Y좌표가 §e" + y + "§a로 설정되었습니다.");
                        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                    } catch (NumberFormatException e) {
                        player.sendMessage("§c올바른 숫자 형식을 입력해주세요.");
                    }
                    new KitAdminEditMenu(g, player, kit).open(player);
                }, () -> {
                    if (canStillEdit()) new KitAdminEditMenu(g, player, kit).open(player);
                });
            }
            case SLOT_VOID_Y_HERE -> {
                double y = player.getLocation().getY();
                kit.setVoidY(y);
                g.kitRegistry().saveKits();
                player.sendMessage("§a[!] 추락 탈락 Y좌표를 내 현재 위치(§e" + y + "§a)로 설정했습니다.");
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                build();
            }
            case SLOT_DELETE -> {
                if (event.isShiftClick() && event.isRightClick()) {
                    g.ffa().arena().dropKitPool(kit);
                    g.kitRegistry().deleteKit(kit.id());
                    g.ffa().clearKitForDeleted(kit);
                    player.sendMessage("§c[!] 킷 " + kit.id() + " 이(가) 삭제되었습니다.");
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 0.8f);
                    new KitAdminMenu(g, player).open(player);
                } else {
                    player.sendMessage("§c[!] 킷을 삭제하려면 Shift + 우클릭을 하세요.");
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
                }
            }
            case SLOT_BACK -> new KitAdminMenu(g, player).open(player);
        }
    }

    private void saveCurrentInventory() {
        PlayerInventory inv = player.getInventory();
        ItemStack[] items = new ItemStack[36];
        for (int i = 0; i < 36; i++) {
            ItemStack item = inv.getItem(i);
            items[i] = (item != null && !item.getType().isAir()) ? item.clone() : null;
        }
        kit.setItems(items);

        ItemStack[] armor = new ItemStack[4];
        ItemStack helm = inv.getHelmet();
        ItemStack chest = inv.getChestplate();
        ItemStack legs = inv.getLeggings();
        ItemStack boots = inv.getBoots();
        armor[0] = (helm != null && !helm.getType().isAir()) ? helm.clone() : null;
        armor[1] = (chest != null && !chest.getType().isAir()) ? chest.clone() : null;
        armor[2] = (legs != null && !legs.getType().isAir()) ? legs.clone() : null;
        armor[3] = (boots != null && !boots.getType().isAir()) ? boots.clone() : null;
        kit.setArmor(armor);

        ItemStack offHand = inv.getItemInOffHand();
        kit.setOffHand(!offHand.getType().isAir() ? offHand.clone() : null);

        g.kitRegistry().saveKits();
        player.sendMessage("§a[!] 현재 인벤토리가 킷 §e" + kit.id() + "§a(으)로 저장되었습니다!");
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.5f);
        build();
    }
}
