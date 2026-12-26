package com.meteus.gui;

import com.meteus.game.DuelSettings;
import com.meteus.kit.Kit;
import com.meteus.util.Messages;
import com.meteus.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;

public final class DuelSettingsMenu extends Menu {

    private final GuiServices g;
    private final Player challenger;
    private final Player target;
    private DuelSettings settings;
    private int kitPage = 0;

    private enum Page { OVERVIEW, KITS, RULES, ROUNDS }
    private Page page = Page.OVERVIEW;
    private static final int SLOT_TARGET_INFO = 4;
    private static final int[] KIT_SLOTS = {
        10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25,
        28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43
    };
    private static final int SLOT_SHOW_HP = 20;
    private static final int SLOT_HUNGER = 22;
    private static final int SLOT_NATURAL_REGEN = 24;
    private static final int SLOT_EXP_ABSORPTION = 29;
    private static final int SLOT_ATTRIBUTE_SWAP = 31;
    private static final int SLOT_SHIELD_STUN = 33;
    private static final int SLOT_WINS_1 = 20;
    private static final int SLOT_WINS_2 = 21;
    private static final int SLOT_WINS_3 = 22;
    private static final int SLOT_WINS_5 = 23;
    private static final int SLOT_WINS_10 = 24;
    private static final int SLOT_WINS_CUSTOM = 31;
    private static final int SLOT_CANCEL = 45;
    private static final int SLOT_SEND = 53;

    public DuelSettingsMenu(GuiServices g, Player challenger, Player target) {
        this(g, challenger, target, null);
    }

    public DuelSettingsMenu(GuiServices g, Player challenger, Player target, Kit initialKit) {
        this.g = g;
        this.challenger = challenger;
        this.target = target;

        Kit selectedKit = initialKit;
        if (selectedKit == null) {
            selectedKit = g.ffa().getKit(challenger);
        }
        if (selectedKit == null && !g.kitRegistry().getKits().isEmpty()) {
            selectedKit = g.kitRegistry().getKits().iterator().next();
        }

        Kit[] allKits = g.kitRegistry().orderedKits().toArray(new Kit[0]);
        for (int i = 0; i < allKits.length; i++) {
            if (allKits[i].equals(selectedKit)) {
                this.kitPage = i / KIT_SLOTS.length;
                break;
            }
        }

        int defaultGoal = g.ffa().getDefaultGoal(challenger.getUniqueId());
        this.settings = DuelSettings.fromKit(selectedKit, defaultGoal);
        this.inventory = Bukkit.createInventory(this, 54, Text.mini("<white>듀얼 설정 · " + Text.escape(target.getName()) + "</white>"));
        build();
    }

    public DuelSettingsMenu(GuiServices g, Player challenger, Player target, DuelSettings settings, int kitPage) {
        this.g = g;
        this.challenger = challenger;
        this.target = target;
        this.settings = settings;
        this.kitPage = kitPage;
        this.inventory = Bukkit.createInventory(this, 54, Text.mini("<white>듀얼 설정 · " + Text.escape(target.getName()) + "</white>"));
        build();
    }

    private void build() {
        inventory.clear();
        for (int i = 0; i < 54; i++) {
            if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) inventory.setItem(i, MenuStyle.pane());
        }
        inventory.setItem(SLOT_TARGET_INFO, targetInfoItem());
        inventory.setItem(SLOT_CANCEL, MenuStyle.icon(Material.ARROW,
                page == Page.OVERVIEW ? "<gray>닫기</gray>" : "<white>기본 설정으로</white>"));
        inventory.setItem(SLOT_SEND, page == Page.OVERVIEW ? sendItem()
                : MenuStyle.icon(Material.LIME_DYE, "<green>설정 완료</green>", "<gray>선택을 저장하고 기본 화면으로 돌아갑니다.</gray>"));
        switch (page) {
            case OVERVIEW -> {
                inventory.setItem(20, MenuStyle.icon(settings.kit() == null ? Material.CHEST : settings.kit().icon(),
                        "<white>킷 선택</white>", "<gray>현재 <yellow>" + kitName() + "</yellow></gray>", "<aqua>클릭하여 변경</aqua>"));
                inventory.setItem(22, MenuStyle.icon(Material.COMPARATOR, "<white>전투 규칙</white>",
                        "<gray>체력 표시·허기·재생 등 6가지 설정</gray>", "<aqua>클릭하여 세부 설정</aqua>"));
                inventory.setItem(24, MenuStyle.icon(Material.GOLD_INGOT, "<white>목표 승수</white>",
                        "<gray>현재 <yellow>" + settings.targetWins() + "선승</yellow></gray>", "<aqua>클릭하여 변경</aqua>"));
                inventory.setItem(31, MenuStyle.icon(Material.PAPER, "<white>신청 내용</white>",
                        "<gray>상대 <white>" + Text.escape(target.getName()) + "</white></gray>",
                        "<gray>킷 <yellow>" + kitName() + "</yellow> · " + settings.targetWins() + "선승</gray>",
                        "<gray>오른쪽 아래에서 신청을 보냅니다.</gray>"));
            }
            case KITS -> {
                Kit[] kits = g.kitRegistry().orderedKits().toArray(new Kit[0]);
                int pages = Math.max(1, (kits.length + KIT_SLOTS.length - 1) / KIT_SLOTS.length);
                kitPage = Math.max(0, Math.min(kitPage, pages - 1));
                for (int i = 0; i < KIT_SLOTS.length && kitPage * KIT_SLOTS.length + i < kits.length; i++) {
                    inventory.setItem(KIT_SLOTS[i], kitItem(kits[kitPage * KIT_SLOTS.length + i]));
                }
                if (kitPage > 0) inventory.setItem(47, pageBtn("<white>이전 킷</white>"));
                if (kitPage + 1 < pages) inventory.setItem(51, pageBtn("<white>다음 킷</white>"));
                inventory.setItem(49, MenuStyle.icon(Material.PAPER, "<gray>" + (kitPage + 1) + " / " + pages + "</gray>"));
            }
            case RULES -> {
                inventory.setItem(SLOT_SHOW_HP, ruleItem("체력 표시", settings.showHp(), Material.GLISTERING_MELON_SLICE, "이름 아래에 체력을 표시합니다."));
                inventory.setItem(SLOT_HUNGER, ruleItem("허기 고정", settings.hungerLocked(), Material.COOKED_BEEF, "전투 중 허기가 줄지 않습니다."));
                inventory.setItem(SLOT_NATURAL_REGEN, ruleItem("자연 재생", settings.naturalRegen(), Material.GOLDEN_APPLE, "포만감으로 체력을 회복합니다."));
                inventory.setItem(SLOT_EXP_ABSORPTION, ruleItem("빠른 경험치 흡수", settings.expAbsorption(), Material.EXPERIENCE_BOTTLE, "경험치를 빠르게 흡수해 수선합니다."));
                inventory.setItem(SLOT_ATTRIBUTE_SWAP, ruleItem("무기 전환", settings.attributeSwap(), Material.IRON_SWORD, "무기를 바꿔도 공격 충전을 유지합니다."));
                inventory.setItem(SLOT_SHIELD_STUN, ruleItem("방패 스턴", settings.shieldStun(), Material.SHIELD, "방패 피격 뒤의 무적 시간을 건너뜁니다."));
                inventory.setItem(40, MenuStyle.icon(Material.MILK_BUCKET, "<gray>킷 기본 규칙으로 초기화</gray>", "<gray>킷과 목표 승수는 유지합니다.</gray>"));
            }
            case ROUNDS -> {
                inventory.setItem(SLOT_WINS_1, roundItem(1, "1선승"));
                inventory.setItem(SLOT_WINS_2, roundItem(2, "2선승"));
                inventory.setItem(SLOT_WINS_3, roundItem(3, "3선승"));
                inventory.setItem(SLOT_WINS_5, roundItem(5, "5선승"));
                inventory.setItem(SLOT_WINS_10, roundItem(10, "10선승"));
                inventory.setItem(SLOT_WINS_CUSTOM, customPromptItem());
            }
        }
    }

    private String kitName() {
        return settings.kit() == null ? "선택 안 됨" : Text.escape(settings.kit().displayName());
    }

    private ItemStack targetInfoItem() {
        ItemStack item = ItemStack.of(Material.PLAYER_HEAD);
        item.editMeta(SkullMeta.class, meta -> {
            meta.setOwningPlayer(target);
            String title = switch (page) {
                case OVERVIEW -> "기본 설정";
                case KITS -> "킷 선택";
                case RULES -> "전투 규칙";
                case ROUNDS -> "목표 승수";
            };
            meta.displayName(Text.item("<white>" + title + " · " + Text.escape(target.getName()) + "</white>"));
            meta.lore(Text.lore(
                    "<gray>핑: <green>" + target.getPing() + "ms</green></gray>",
                    "<gray>선택한 설정으로 1v1 대결을 신청합니다.</gray>"
            ));
        });
        return item;
    }

    /** 킷 선택 버튼. 표시 이름의 {@code <} 와 {@code \} 는 태그가 되지 않는다. */
    public static Component kitChoiceTitle(boolean selected, String displayName) {
        String name = Text.escape(displayName);
        return Text.item(selected
                ? "<aqua>✔ " + name + "</aqua>"
                : "<white>" + name + "</white>");
    }

    /** 킷 기본 설정 한 줄. 색 이름과 표시 이름은 글자로 남긴다. */
    public static Component kitDefaultLine(String colorText, String displayName) {
        return Text.item("<gray>기본 설정: " + Text.escape(colorText) + Text.escape(displayName) + "</gray>");
    }

    /** 신청 버튼의 킷 줄. 표시 이름은 글자로 남긴다. */
    public static Component sendKitLine(String displayName) {
        return Text.item("<gray>킷: <yellow>" + Text.escape(displayName) + "</yellow></gray>");
    }

    private ItemStack kitItem(Kit kit) {
        boolean selected = kit.equals(settings.kit());
        ItemStack item = MenuStyle.icon(kit.icon(), kitChoiceTitle(selected, kit.displayName()),
                List.of(Text.item(selected ? "<aqua>선택됨</aqua>" : "<gray>클릭하여 선택</gray>")));
        item.editMeta(meta -> meta.setEnchantmentGlintOverride(selected));
        return item;
    }

    private ItemStack ruleItem(String name, boolean enabled, Material mat, String desc) {
        return MenuStyle.icon(mat, "<white>" + name + "</white>", "<gray>" + desc + "</gray>",
                "<gray>현재 " + (enabled ? "<aqua>켜짐</aqua>" : "<gray>꺼짐</gray>") + "</gray>", "<gray>클릭하여 전환</gray>");
    }

    private ItemStack roundItem(int wins, String label) {
        boolean selected = settings.targetWins() == wins;
        ItemStack item = MenuStyle.icon(selected ? Material.EMERALD : Material.LAPIS_LAZULI,
                (selected ? "<aqua>✔ " : "<white>") + label + (selected ? "</aqua>" : "</white>"),
                "<gray>먼저 " + wins + "승을 달성하면 승리합니다.</gray>",
                selected ? "<aqua>현재 선택</aqua>" : "<gray>클릭하여 선택</gray>");
        item.editMeta(meta -> meta.setEnchantmentGlintOverride(selected));
        return item;
    }

    private ItemStack customPromptItem() {
        return MenuStyle.icon(Material.NAME_TAG, "<white>직접 입력</white>",
                "<gray>현재 <yellow>" + settings.targetWins() + "선승</yellow></gray>",
                "<gray>채팅으로 1~10 사이의 승수를 입력합니다.</gray>");
    }

    private ItemStack sendItem() {
        return MenuStyle.icon(Material.LIME_CONCRETE, "<green>대결 신청 보내기</green>",
                "<gray>상대 <white>" + Text.escape(target.getName()) + "</white></gray>",
                "<gray>킷 <yellow>" + kitName() + "</yellow> · " + settings.targetWins() + "선승</gray>");
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;

        int slot = event.getRawSlot();

        if (slot == SLOT_CANCEL || (slot == SLOT_SEND && page != Page.OVERVIEW)) {
            if (page == Page.OVERVIEW) challenger.closeInventory();
            else { page = Page.OVERVIEW; build(); }
            return;
        }
        if (page == Page.OVERVIEW) {
            if (slot == 20 || slot == 22 || slot == 24) {
                page = slot == 20 ? Page.KITS : slot == 22 ? Page.RULES : Page.ROUNDS;
                build();
            } else if (slot == SLOT_SEND && settings.kit() != null) {
                challenger.closeInventory();
                g.ffa().setDefaultGoal(challenger.getUniqueId(), settings.targetWins());
                g.ffa().sendDuelRequest(challenger, target, settings);
            }
            return;
        }
        if (page == Page.RULES && slot == 40) {
            settings = DuelSettings.fromKit(settings.kit(), settings.targetWins());
            build();
            return;
        }

        // 0. Kit page navigation
        Kit[] kits = g.kitRegistry().orderedKits().toArray(new Kit[0]);
        int pageSize = KIT_SLOTS.length;
        int totalPages = Math.max(1, (kits.length + pageSize - 1) / pageSize);
        int startIdx = kitPage * pageSize;

        if (page == Page.KITS && slot == 47 && kitPage > 0) {
            kitPage--;
            challenger.playSound(challenger.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
            build();
            return;
        }

        if (page == Page.KITS && slot == 51 && kitPage < totalPages - 1) {
            kitPage++;
            challenger.playSound(challenger.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
            build();
            return;
        }

        // 1. Kit selection
        for (int i = 0; i < KIT_SLOTS.length; i++) {
            if (page == Page.KITS && KIT_SLOTS[i] == slot) {
                int idx = startIdx + i;
                if (idx < kits.length) {
                    settings = settings.withKit(kits[idx]);
                    challenger.playSound(challenger.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                    build();
                }
                return;
            }
        }

        if (page == Page.KITS) return;

        // 2. Rules
        if (page == Page.RULES && slot == SLOT_SHOW_HP) {
            settings = settings.withShowHp(!settings.showHp());
            playToggleSound();
            build();
            return;
        }
        if (page == Page.RULES && slot == SLOT_HUNGER) {
            settings = settings.withHungerLocked(!settings.hungerLocked());
            playToggleSound();
            build();
            return;
        }
        if (page == Page.RULES && slot == SLOT_NATURAL_REGEN) {
            settings = settings.withNaturalRegen(!settings.naturalRegen());
            playToggleSound();
            build();
            return;
        }
        if (page == Page.RULES && slot == SLOT_EXP_ABSORPTION) {
            settings = settings.withExpAbsorption(!settings.expAbsorption());
            playToggleSound();
            build();
            return;
        }
        if (page == Page.RULES && slot == SLOT_ATTRIBUTE_SWAP) {
            settings = settings.withAttributeSwap(!settings.attributeSwap());
            playToggleSound();
            build();
            return;
        }
        if (page == Page.RULES && slot == SLOT_SHIELD_STUN) {
            settings = settings.withShieldStun(!settings.shieldStun());
            playToggleSound();
            build();
            return;
        }

        if (page == Page.RULES) return;

        // 3. Rounds
        if (slot == SLOT_WINS_1) {
            settings = settings.withTargetWins(1);
            playRoundSound();
            build();
            return;
        }
        if (slot == SLOT_WINS_2) {
            settings = settings.withTargetWins(2);
            playRoundSound();
            build();
            return;
        }
        if (slot == SLOT_WINS_3) {
            settings = settings.withTargetWins(3);
            playRoundSound();
            build();
            return;
        }
        if (slot == SLOT_WINS_5) {
            settings = settings.withTargetWins(5);
            playRoundSound();
            build();
            return;
        }
        if (slot == SLOT_WINS_10) {
            settings = settings.withTargetWins(10);
            playRoundSound();
            build();
            return;
        }
        if (slot == SLOT_WINS_CUSTOM) {
            challenger.closeInventory();
            com.meteus.listener.ChatPromptListener.prompt(challenger, "1v1 목표 승수를 입력하세요 (1 ~ 10):", input -> {
                if (!challenger.isOnline()) return;
                if (!target.isOnline()) {
                    challenger.sendMessage(Text.mini("<red>상대방이 오프라인 상태가 되었습니다.</red>"));
                    return;
                }
                if (g.ffa() != null) {
                    String blocked = g.ffa().actionRestriction(challenger, "대결을 설정할", false);
                    if (blocked != null) {
                        challenger.sendMessage(Text.mini("<red>" + blocked + "</red>"));
                        return;
                    }
                    if (!g.ffa().isAvailableForDuel(challenger)) {
                        challenger.sendMessage(Messages.playerBusy());
                        return;
                    }
                    if (g.ffa().isInFight(target) || g.ffa().isSpectating(target)) {
                        challenger.sendMessage(Text.mini("<red>" + Text.escape(target.getName()) + "</red><gray>님은 지금 "
                                + (g.ffa().isInFight(target) ? "1v1 전투" : "관전")
                                + " 중입니다. 잠시 후 다시 신청하세요.</gray>"));
                        return;
                    }
                    if (!g.ffa().isAvailableForDuel(target)) {
                        challenger.sendMessage(Messages.targetInOtherMode());
                        return;
                    }
                }
                try {
                    int rounds = Integer.parseInt(input.trim());
                    if (rounds >= 1 && rounds <= 10) {
                        settings = settings.withTargetWins(rounds);
                        challenger.sendMessage(Text.mini("<green>[!] 1v1 목표 승수가 <gold><bold>" + rounds + "선승제</bold></gold><green>(으)로 설정되었습니다.</green>"));
                        challenger.playSound(challenger.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.5f);
                    } else {
                        challenger.sendMessage(Text.mini("<red>목표 승수는 1 ~ 10 사이의 정수여야 합니다.</red>"));
                    }
                } catch (NumberFormatException e) {
                    challenger.sendMessage(Text.mini("<red>올바른 숫자를 입력해주세요. 예: 3</red>"));
                }
                if (challenger.isOnline() && target.isOnline()
                        && (g.ffa() == null || (g.ffa().isAvailableForDuel(challenger) && g.ffa().isAvailableForDuel(target)))) {
                    page = Page.ROUNDS; build(); open(challenger);
                }
            }, () -> {
                if (challenger.isOnline() && target.isOnline()) {
                    if (g.ffa() != null) {
                        if (!g.ffa().isAvailableForDuel(challenger) || !g.ffa().isAvailableForDuel(target)) {
                            return;
                        }
                    }
                    page = Page.ROUNDS; build(); open(challenger);
                }
            });
            return;
        }

    }

    private void playToggleSound() {
        challenger.playSound(challenger.getLocation(), Sound.BLOCK_LEVER_CLICK, 0.8f, 1.4f);
    }

    private void playRoundSound() {
        challenger.playSound(challenger.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.6f);
    }

    private ItemStack pageBtn(String title) {
        ItemStack item = ItemStack.of(Material.ARROW);
        item.editMeta(meta -> {
            meta.displayName(Text.item(title));
            meta.lore(Text.lore("<gray>클릭하여 킷 목록 페이지 이동</gray>"));
        });
        return item;
    }

}
