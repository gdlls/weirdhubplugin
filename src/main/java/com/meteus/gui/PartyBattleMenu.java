package com.meteus.gui;

import com.meteus.battle.BattleMode;
import com.meteus.battle.LeagueSchedule;
import com.meteus.battle.PartyBattleService;
import com.meteus.kit.Kit;
import com.meteus.social.Party;
import com.meteus.social.SocialServices;
import com.meteus.social.SocialText;
import com.meteus.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 팀전 선택 화면.
 *
 * <p>모드 → (리그면 팀 인원) → 킷 → (대항전이면 상대 파티장) 순서로 고르게 한다.
 * 단계가 바뀌어도 같은 인벤토리를 다시 그리므로 화면이 깜빡이지 않는다.</p>
 */
public final class PartyBattleMenu extends Menu {

    private enum Stage { MODE, TEAM_SIZE, KIT, TARGET, CONFIRM }

    private static final int SLOT_BACK = 0;
    private static final int SLOT_HEADER = 4;
    private static final int SLOT_CLOSE = 8;
    private static final int SLOT_PREV = 45;
    private static final int SLOT_NEXT = 53;
    private static final int[] ENTRY_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };

    private final SocialServices services;
    private final Player player;
    private Stage stage = Stage.MODE;
    private BattleMode mode;
    private int teamSize = 2;
    private Kit selectedKit;
    private int kitPage;
    private int targetPage;
    private UUID selectedTarget;
    private boolean submitted;

    /** 아이콘을 실제로 올려 둔 슬롯 → 그 칸의 선택 값. ENTRY_SLOTS 순서와 무관하다. */
    private final Map<Integer, Object> slotTargets = new HashMap<>();

    public PartyBattleMenu(SocialServices services, Player player) {
        this.services = services;
        this.player = player;
        this.inventory = Bukkit.createInventory((InventoryHolder) this, 54,
                Text.mini("<white>팀전</white>"));
        render();
    }

    // ------------------------------------------------------------------
    // 렌더링
    // ------------------------------------------------------------------

    private void render() {
        inventory.clear();
        for (int i = 0; i < 54; i++) {
            if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) inventory.setItem(i, MenuStyle.pane());
        }
        slotTargets.clear();

        inventory.setItem(SLOT_BACK, SocialIcons.icon(Material.ARROW,
                "<white>◀ 뒤로</white>",
                "<gray>" + (stage == Stage.MODE ? "파티 메뉴로 돌아갑니다." : "이전 단계로 돌아갑니다.") + "</gray>"));
        inventory.setItem(SLOT_CLOSE, SocialIcons.icon(Material.BARRIER,
                "<red><bold>닫기</bold></red>", "<gray>메뉴를 닫습니다.</gray>"));

        if (services.battle() != null && services.battle().isInBattle(player)) {
            inventory.setItem(22, MenuStyle.icon(Material.CLOCK, "<aqua>팀전 진행 중</aqua>",
                    services.battle().statusLine(player), "<gray>경기 진행은 자동으로 이어집니다.</gray>"));
            inventory.setItem(40, MenuStyle.icon(Material.RED_BED, "<red>팀전에서 나가기</red>", "<gray>이번 경기에서 탈락하고 이후 경기에서도 빠집니다.</gray>"));
            return;
        }
        switch (stage) {
            case MODE -> renderMode();
            case TEAM_SIZE -> renderTeamSize();
            case KIT -> renderKits();
            case TARGET -> chooseOpponent();
            case CONFIRM -> renderConfirmation();
        }
    }

    private void renderMode() {
        Party party = services.parties().partyOf(player);
        int ready = services.battle() == null ? 0 : services.battle().eligibleCount(party);
        if (services.battle() != null && services.battle().hasChallenge(player)) {
            inventory.setItem(38, MenuStyle.icon(Material.LIME_CONCRETE, "<aqua>받은 도전 수락</aqua>", "<gray>수락하면 상대 파티와 경기를 시작합니다.</gray>"));
            inventory.setItem(42, MenuStyle.icon(Material.GRAY_DYE, "<gray>도전 거절</gray>"));
        }
        inventory.setItem(SLOT_HEADER, SocialIcons.icon(Material.DIAMOND_SWORD,
                "<white>팀전 모드 선택</white>",
                "<gray>출전 가능 <white>" + ready + "명</white> · 전투·관전 중인 인원 제외</gray>"));

        slotTargets.put(20, BattleMode.RANDOM);
        inventory.setItem(20, SocialIcons.icon(Material.DIAMOND_SWORD,
                "<white>" + BattleMode.RANDOM.label() + "</white>",
                "<gray>같은 파티를 무작위로 <white>절반씩</white> 갈라</gray>",
                "<gray>단판으로 붙습니다.</gray>",
                "<gray>최소 2명 · 출전 가능 인원 자동 참가</gray>",
                "<green>클릭하여 킷 선택</green>"));

        slotTargets.put(22, BattleMode.VERSUS);
        inventory.setItem(22, SocialIcons.icon(Material.CROSSBOW,
                "<white>" + BattleMode.VERSUS.label() + "</white>",
                "<gray>다른 파티에 도전장을 보내</gray>",
                "<gray>파티 대 파티로 겨룹니다.</gray>",
                "<dark_gray>상대 파티장이 수락하면 시작</dark_gray>",
                "<green>클릭하여 킷 선택</green>"));

        slotTargets.put(24, BattleMode.LEAGUE);
        inventory.setItem(24, SocialIcons.icon(Material.GOLDEN_HELMET,
                "<white>" + BattleMode.LEAGUE.label() + "</white>",
                "<gray>파티를 여러 팀으로 나눠</gray>",
                "<gray>모든 팀이 서로 한 번씩 붙는</gray>",
                "<gray>풀리그를 진행합니다.</gray>",
                "<dark_gray>순위표 · 부전승 · 우승 발표</dark_gray>",
                "<green>클릭하여 팀 인원 선택</green>"));
    }

    private void renderTeamSize() {
        inventory.setItem(SLOT_HEADER, SocialIcons.icon(Material.GOLDEN_HELMET,
                "<white>팀당 인원 선택</white>",
                "<gray>팀 하나에 몇 명씩 넣을지 고릅니다.</gray>",
                "<dark_gray>남는 인원도 한 팀으로 참가합니다.</dark_gray>"));

        Party party = services.parties().partyOf(player);
        int online = services.battle() == null ? 0 : services.battle().eligibleCount(party);
        int max = Math.max(1, Math.min(8, services.config().battleMaxTeamSize()));
        int[] gridSlots = {19, 21, 23, 25, 28, 30, 32, 34};
        for (int size = 1; size <= max; size++) {
            int slot = gridSlots[size - 1];
            int teams = LeagueSchedule.teamCount(online, size);
            boolean available = teams >= 2 && teams <= 8;
            if (available) {
                slotTargets.put(slot, size);
            }
            List<String> lore = new ArrayList<>();
            lore.add("<gray>예상 팀 수 <white>" + Math.max(1, teams) + "</white>개</gray>");
            lore.add("<gray>예상 경기 수 <white>"
                    + (teams >= 2 ? teams * (teams - 1) / 2 : 0) + "</white>경기</gray>");
            lore.add("<dark_gray>현재 출전 가능 인원 " + online + "명</dark_gray>");
            lore.add(available ? "<aqua>클릭하여 선택</aqua>" : teams > 8 ? "<red>최대 8팀까지 가능합니다.</red>" : "<red>최소 2팀이 필요합니다.</red>");
            inventory.setItem(slot, SocialIcons.icon(size == 1 ? Material.IRON_SWORD : Material.IRON_HELMET,
                    "<yellow><bold>" + size + "인 팀</bold></yellow>", lore));
        }
    }

    private void renderKits() {
        inventory.setItem(SLOT_HEADER, SocialIcons.icon(Material.CHEST,
                "<white>킷 선택</white>",
                "<gray>모드: <white>" + (mode == null ? "-" : mode.label()) + "</white>"
                        + (mode == BattleMode.LEAGUE
                            ? " <dark_gray>·</dark_gray> 팀당 <white>" + teamSize + "명</white></gray>"
                            : "</gray>"),
                "<gray>모든 참가자에게 이 킷의 장비가 지급됩니다.</gray>"));

        List<Kit> kits = new ArrayList<>(services.kits().orderedKits());
        int pageSize = ENTRY_SLOTS.length;
        int maxPage = kits.isEmpty() ? 0 : (kits.size() - 1) / pageSize;
        if (kitPage > maxPage) kitPage = maxPage;
        int from = kitPage * pageSize;

        int shown = 0;
        for (int i = from; i < kits.size() && shown < pageSize; i++) {
            Kit kit = kits.get(i);
            slotTargets.put(ENTRY_SLOTS[shown], kit);
            List<String> lore = new ArrayList<>();
            lore.add("<gray>모든 참가자에게 같은 킷을 지급합니다.</gray>");
            if (kit.id().equalsIgnoreCase("BOXING")) lore.add("<aqua>팀 합산 100타로 승부</aqua>");
            else if (kit.isUndying()) lore.add("<aqua>링아웃으로 승부</aqua>");
            lore.add("<green>클릭하여 선택</green>");
            inventory.setItem(ENTRY_SLOTS[shown], SocialIcons.icon(kit.icon(),
                    "<white>" + Text.escape(kit.displayName()) + "</white>", lore));
            shown++;
        }
        if (shown == 0) {
            inventory.setItem(22, SocialIcons.icon(Material.PAPER,
                    "<red><bold>사용할 수 있는 킷이 없습니다</bold></red>"));
        }
        if (kitPage > 0) {
            inventory.setItem(SLOT_PREV, SocialIcons.icon(Material.ARROW,
                    "<yellow><bold>◀ 이전 페이지</bold></yellow>", "<gray>이전 킷 목록</gray>"));
        }
        if (kitPage < maxPage) {
            inventory.setItem(SLOT_NEXT, SocialIcons.icon(Material.ARROW,
                    "<yellow><bold>다음 페이지 ▶</bold></yellow>", "<gray>다음 킷 목록</gray>"));
        }
    }

    private void renderConfirmation() {
        Party party = services.parties().partyOf(player);
        int ready = services.battle() == null ? 0 : services.battle().eligibleCount(party);
        inventory.setItem(SLOT_HEADER, MenuStyle.icon(Material.PAPER, "<white>시작 전 확인</white>",
                "<gray>설정을 확인하고 아래 버튼을 누르세요.</gray>"));
        List<String> lines = new ArrayList<>();
        lines.add("<gray>모드 <white>" + mode.label() + "</white></gray>");
        lines.add("<gray>킷 <yellow>" + Text.escape(selectedKit.displayName()) + "</yellow></gray>");
        lines.add("<gray>우리 파티 출전 가능 <white>" + ready + "명</white></gray>");
        if (mode == BattleMode.LEAGUE) {
            int teams = LeagueSchedule.teamCount(ready, teamSize);
            lines.add("<gray>팀당 " + teamSize + "명 · " + teams + "팀 · " + LeagueSchedule.matchCount(teams) + "경기</gray>");
        }
        if (mode == BattleMode.VERSUS) {
            Player target = Bukkit.getPlayer(selectedTarget);
            Party other = target == null ? null : services.parties().partyOf(target);
            lines.add("<gray>상대 <white>" + (target == null ? "접속 종료" : Text.escape(target.getName())) + "</white></gray>");
            lines.add("<gray>상대 출전 가능 <white>" + (services.battle() == null ? 0 : services.battle().eligibleCount(other)) + "명</white></gray>");
            lines.add("<gray>상대 파티장이 수락하면 시작합니다.</gray>");
        }
        inventory.setItem(22, MenuStyle.icon(selectedKit.icon(), "<white>선택한 경기</white>", lines));
        inventory.setItem(40, MenuStyle.icon(Material.LIME_CONCRETE,
                mode == BattleMode.VERSUS ? "<aqua>도전장 보내기</aqua>" : "<aqua>팀전 시작</aqua>"));
    }

    private UUID ownPartyId() {
        Party p = services.parties().partyOf(player);
        return p == null ? null : p.id();
    }

    // ------------------------------------------------------------------
    // 클릭
    // ------------------------------------------------------------------

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;
        int slot = event.getRawSlot();

        if (submitted) return;
        PartyBattleService battle = services.battle();
        if (battle != null && battle.isInBattle(player)) {
            if (slot == 40) new ConfirmMenu(services.plugin(), "팀전에서 나갈까요?", () -> {
                battle.withdraw(player); player.closeInventory();
            }, () -> open(player)).open(player);
            else if (slot == SLOT_CLOSE) player.closeInventory();
            else if (slot == SLOT_BACK) new PartyMenu(services, player).open(player);
            return;
        }

        if (slot == SLOT_CLOSE) {
            player.closeInventory();
            player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1f);
            return;
        }
        if (slot == SLOT_BACK) {
            back();
            return;
        }
        if (slot == SLOT_PREV) {
            if (stage == Stage.KIT && kitPage > 0) {
                kitPage--;
                player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                render();
                return;
            }
            if (stage == Stage.TARGET && targetPage > 0) {
                targetPage--;
                player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                render();
                return;
            }
        }
        if (slot == SLOT_NEXT) {
            if (stage == Stage.KIT) {
                int maxPage = Math.max(0, (services.kits().orderedKits().size() - 1) / ENTRY_SLOTS.length);
                if (kitPage < maxPage) {
                    kitPage++;
                    player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                    render();
                    return;
                }
            }
            if (stage == Stage.TARGET) {
                targetPage++;
                player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                render();
                return;
            }
        }

        Party party = services.parties().partyOf(player);
        if (battle == null) { player.sendMessage(SocialText.battle(describe(PartyBattleService.StartResult.DISABLED, null))); return; }
        if (party == null || !party.isLeader(player.getUniqueId())) {
            player.sendMessage(SocialText.battle(describe(party == null ? PartyBattleService.StartResult.NOT_IN_PARTY : PartyBattleService.StartResult.NOT_LEADER, null)));
            return;
        }
        if (stage == Stage.MODE && (slot == 38 || slot == 42)) {
            if (slot == 38) {
                PartyBattleService.StartResult result = battle.acceptChallenge(player);
                player.sendMessage(SocialText.battle(describe(result, null)));
                if (result == PartyBattleService.StartResult.OK) { submitted = true; player.closeInventory(); }
                else render();
            } else { battle.denyChallenge(player); render(); }
            return;
        }
        if (stage == Stage.CONFIRM) {
            if (slot != 40) return;
            if (mode != BattleMode.VERSUS) { startBattle(selectedKit); return; }
            Player leader = Bukkit.getPlayer(selectedTarget);
            if (leader == null) { player.sendMessage(SocialText.battle("<gray>상대가 접속을 종료했습니다.</gray>")); stage = Stage.TARGET; render(); return; }
            PartyBattleService.StartResult result = battle.challenge(player, leader.getName(), selectedKit);
            player.sendMessage(SocialText.battle(describe(result, leader.getName())));
            if (result == PartyBattleService.StartResult.OK) { submitted = true; player.closeInventory(); }
            else render();
            return;
        }

        Object target = slotTargets.get(slot);
        if (target == null) return;

        switch (stage) {
            case MODE -> {
                if (!(target instanceof BattleMode chosen)) return;
                mode = chosen;
                kitPage = 0;
                targetPage = 0;
                player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                stage = chosen == BattleMode.LEAGUE ? Stage.TEAM_SIZE : Stage.KIT;
                render();
            }
            case TEAM_SIZE -> {
                if (!(target instanceof Integer size)) return;
                teamSize = size;
                kitPage = 0;
                player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
                stage = Stage.KIT;
                render();
            }
            case KIT -> {
                if (!(target instanceof Kit kit)) return;
                selectedKit = kit;
                targetPage = 0;
                player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1.3f);
                if (mode == BattleMode.VERSUS) {
                    stage = Stage.TARGET;
                    chooseOpponent();
                } else {
                    stage = Stage.CONFIRM;
                    render();
                }
            }
            case TARGET -> {
                if (!(target instanceof UUID targetId) || selectedKit == null) return;
                selectedTarget = targetId;
                stage = Stage.CONFIRM;
                render();
            }
            case CONFIRM -> { }

        }
    }

    private void chooseOpponent() {
        PlayerRequestInput.open(services.plugin(), player, "대항전 상대 파티장", target -> {
            Party other = services.parties().partyOf(target);
            return other != null && other.isLeader(target.getUniqueId()) && !other.id().equals(ownPartyId())
                    && !services.battle().isInBattle(target)
                    && !services.friends().isBlockedEither(player.getUniqueId(), target.getUniqueId());
        }, input -> {
            Player target = Bukkit.getPlayerExact(input);
            Party other = target == null ? null : services.parties().partyOf(target);
            if (other == null || !other.isLeader(target.getUniqueId()) || other.id().equals(ownPartyId())
                    || services.friends().isBlockedEither(player.getUniqueId(), target.getUniqueId())) {
                player.sendMessage(SocialText.battle("<red>도전할 상대 파티장을 찾을 수 없습니다.</red>"));
                stage = Stage.KIT;
            } else {
                selectedTarget = target.getUniqueId();
                stage = Stage.CONFIRM;
            }
            render(); open(player);
        }, () -> { stage = Stage.KIT; render(); open(player); });
    }

    private void startBattle(Kit kit) {
        PartyBattleService battle = services.battle();
        if (battle == null) {
            player.sendMessage(SocialText.battle("<red>팀전이 비활성화되어 있습니다.</red>"));
            return;
        }
        PartyBattleService.StartResult result = mode == BattleMode.LEAGUE
                ? battle.startLeague(player, teamSize, kit)
                : battle.startRandom(player, kit);
        player.sendMessage(SocialText.battle(describe(result, null)));
        if (result == PartyBattleService.StartResult.OK) {
            submitted = true;
            player.playSound(player, Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
            player.closeInventory();
        } else {
            player.playSound(player, Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
            render();
        }
    }

    private void back() {
        switch (stage) {
            case MODE -> {
                new PartyMenu(services, player).open(player);
                return;
            }
            case CONFIRM -> stage = mode == BattleMode.VERSUS ? Stage.TARGET : Stage.KIT;
            case TEAM_SIZE -> stage = Stage.MODE;
            case TARGET -> stage = Stage.KIT;
            case KIT -> stage = mode == BattleMode.LEAGUE ? Stage.TEAM_SIZE : Stage.MODE;
        }
        player.playSound(player, Sound.UI_BUTTON_CLICK, 0.7f, 1f);
        render();
    }

    public static String describe(PartyBattleService.StartResult result, String target) {
        String name = Text.escape(target == null ? "" : target);
        return switch (result) {
            case OK -> target == null
                    ? "<aqua>경기가 접수되었습니다.</aqua> <gray>아레나 준비 후 이동합니다.</gray>"
                    : "<white>" + name + "</white><gray>님에게 도전장을 보냈습니다.</gray>";
            case DISABLED -> "<red>팀전이 비활성화되어 있습니다.</red>";
            case NOT_IN_PARTY -> "<red>먼저 파티를 만들거나 참가하세요.</red>";
            case NOT_LEADER -> "<red>팀전은 파티장만 시작할 수 있습니다.</red>";
            case NOT_ENOUGH_MEMBERS -> "<red>출전 인원이 부족합니다. (최소 2명)</red>";
            case ALREADY_IN_BATTLE -> "<red>이미 팀전에 참가 중입니다.</red>";
            case BUSY -> "<red>전투·관전 중에는 시작할 수 없습니다. 먼저 전투를 마치세요.</red>";
            case KIT_NOT_FOUND -> "<red>해당 킷을 찾을 수 없습니다.</red>";
            case NO_TARGET -> "<red>대상 파티를 찾을 수 없습니다.</red>";
            case TARGET_NOT_LEADER -> "<red>상대 파티장에게만 도전할 수 있습니다.</red>";
            case TOO_MANY_TEAMS -> "<red>최대 8팀까지 가능합니다. 팀당 인원을 늘려 주세요.</red>";
            case SELF -> "<red>자기 자신과는 대전할 수 없습니다.</red>";
            case NO_CHALLENGE -> "<red>대기 중인 도전장이 없습니다.</red>";
            case BLOCKED -> "<red>차단 관계인 플레이어에게는 도전장을 보낼 수 없습니다.</red>";
        };
    }
}
