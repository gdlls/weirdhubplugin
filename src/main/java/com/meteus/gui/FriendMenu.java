package com.meteus.gui;

import com.meteus.social.FriendService;
import com.meteus.social.PartyService;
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
import java.util.List;
import java.util.UUID;

/**
 * 친구 메뉴 (6줄).
 *
 * <p>상단 탭으로 [친구 목록] · [받은 요청] · [보낸 요청] · [차단] 을 오가고,
 * 목록은 28칸 단위로 페이징한다. 각 항목은 실제 스킨이 적용된 플레이어 머리로 표시한다.</p>
 *
 * <p>조작</p>
 * <ul>
 *   <li>친구 목록 — 좌클릭: 즉시 파티 초대 / 우클릭: 친구 삭제</li>
 *   <li>받은 요청 — 좌클릭: 수락 / 우클릭: 거절</li>
 *   <li>보낸 요청 — 클릭: 요청 취소</li>
 *   <li>차단 목록 — 클릭: 차단 해제</li>
 * </ul>
 */
public final class FriendMenu extends Menu {

    public enum Tab {
        FRIENDS("친구 목록", Material.NAME_TAG),
        INCOMING("받은 요청", Material.WRITABLE_BOOK),
        OUTGOING("보낸 요청", Material.PAPER),
        BLOCKS("차단 목록", Material.BARRIER);

        private final String label;
        private final Material icon;

        Tab(String label, Material icon) {
            this.label = label;
            this.icon = icon;
        }

        public String label() { return label; }
        Material icon() { return icon; }
    }

    private record Entry(UUID uuid, String name, long ts, boolean online) {}

    private static final int PAGE_SIZE = 28;
    private static final int[] ENTRY_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34,
            37, 38, 39, 40, 41, 42, 43
    };
    private static final int SLOT_ADD = 4;
    private static final int SLOT_CLOSE = 8;
    private static final int SLOT_PREV = 45;
    private static final int SLOT_PAGE = 49;
    private static final int SLOT_NEXT = 53;

    private final SocialServices services;
    private final Player player;
    private final Tab tab;
    private final int page;
    private final List<Entry> entries;

    public static void open(SocialServices services, Player player) {
        open(services, player, Tab.FRIENDS, 0);
    }

    public static void open(SocialServices services, Player player, Tab tab, int page) {
        new FriendMenu(services, player, tab, page).open(player);
    }

    private boolean busy;

    private FriendMenu(SocialServices services, Player player, Tab tab, int page) {
        this.services = services;
        this.player = player;
        this.tab = tab == null ? Tab.FRIENDS : tab;
        this.entries = collectEntries();

        int maxPage = Math.max(0, (entries.size() - 1) / PAGE_SIZE);
        this.page = Math.max(0, Math.min(page, maxPage));

        this.inventory = Bukkit.createInventory((InventoryHolder) this, 54,
                Text.mini("<white>친구</white>"));

        for (int i = 0; i < 54; i++) this.inventory.setItem(i, MenuStyle.pane());

        inventory.setItem(6, MenuStyle.icon(Material.COMPARATOR, "<white>요청 설정</white>", "<gray>모루 입력 · 머리 클릭 선택</gray>"));
        renderTabs();
        renderEntries();
        renderFooter();
    }

    private List<Entry> collectEntries() {
        UUID me = player.getUniqueId();
        List<Entry> out = new ArrayList<>();
        switch (tab) {
            case FRIENDS -> {
                for (FriendService.Friend f : services.friends().friendsOf(me)) {
                    out.add(new Entry(f.uuid(), f.name(), f.since(), FriendService.isOnline(f.uuid())));
                }
            }
            case INCOMING -> {
                for (FriendService.Request r : services.friends().incomingOf(me)) {
                    out.add(new Entry(r.uuid(), r.name(), r.ts(), FriendService.isOnline(r.uuid())));
                }
            }
            case OUTGOING -> {
                for (FriendService.Request r : services.friends().outgoingOf(me)) {
                    out.add(new Entry(r.uuid(), r.name(), r.ts(), FriendService.isOnline(r.uuid())));
                }
            }
            case BLOCKS -> {
                for (FriendService.Friend f : services.friends().blocksOf(me)) {
                    out.add(new Entry(f.uuid(), f.name(), f.since(), FriendService.isOnline(f.uuid())));
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 렌더링
    // ------------------------------------------------------------------

    private void renderTabs() {
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            Tab t = tabs[i];
            boolean selected = t == tab;
            int count = countFor(t);
            List<String> lore = new ArrayList<>();
            lore.add(MenuStyle.SEP_SHORT);
            lore.add(selected ? "<aqua>지금 보고 있는 탭</aqua>" : "<gray>클릭하여 이 탭으로 이동</gray>");
            lore.add("<dark_gray>항목 " + count + "개</dark_gray>");
            inventory.setItem(i, SocialIcons.tab(t.icon(), (selected ? "<aqua>" : "<gray>")
                    + t.label() + (selected ? "</aqua>" : "</gray>"), selected, lore));
        }
        inventory.setItem(SLOT_ADD, SocialIcons.icon(Material.PLAYER_HEAD,
                "<aqua>친구 요청</aqua>",
                MenuStyle.SEP_SHORT,
                "<gray>닉네임을 입력하거나 접속 중인",
                "<gray>플레이어 목록에서 골라 요청합니다.",
                MenuStyle.SEP_SHORT,
                "<green>클릭하여 열기</green>"));
        inventory.setItem(SLOT_CLOSE, SocialIcons.icon(Material.BARRIER,
                "<red>닫기</red>",
                "<gray>친구 메뉴를 닫습니다.</gray>"));
    }

    private int countFor(Tab t) {
        UUID me = player.getUniqueId();
        return switch (t) {
            case FRIENDS -> services.friends().friendsOf(me).size();
            case INCOMING -> services.friends().incomingOf(me).size();
            case OUTGOING -> services.friends().outgoingOf(me).size();
            case BLOCKS -> services.friends().blocksOf(me).size();
        };
    }

    private void renderEntries() {
        if (entries.isEmpty()) {
            inventory.setItem(22, emptyIcon());
            return;
        }
        int from = page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int index = from + i;
            if (index >= entries.size()) break;
            inventory.setItem(ENTRY_SLOTS[i], entryIcon(entries.get(index)));
        }
    }

    private ItemStack entryIcon(Entry e) {
        List<String> lore = new ArrayList<>();
        lore.add(MenuStyle.SEP_SHORT);
        lore.add("<gray>상태 " + SocialIcons.onlineTag(e.online()));
        switch (tab) {
            case FRIENDS -> {
                lore.add("<dark_gray>친구가 된 시점 " + SocialIcons.relative(System.currentTimeMillis() - e.ts()) + "</dark_gray>");
                lore.add(MenuStyle.SEP_SHORT);
                lore.add("<aqua>좌클릭</aqua> <gray>— 파티 초대</gray>");
                lore.add("<red>우클릭</red> <gray>— 친구 삭제</gray>");
            }
            case INCOMING -> {
                lore.add("<dark_gray>요청 시각 " + SocialIcons.relative(System.currentTimeMillis() - e.ts()) + "</dark_gray>");
                lore.add(MenuStyle.SEP_SHORT);
                lore.add("<green>좌클릭</green> <gray>— 수락</gray>");
                lore.add("<red>우클릭</red> <gray>— 거절</gray>");
            }
            case OUTGOING -> {
                lore.add("<dark_gray>보낸 지 " + SocialIcons.relative(System.currentTimeMillis() - e.ts()) + "</dark_gray>");
                lore.add("<yellow>아직 상대가 응답하지 않았습니다.</yellow>");
                lore.add(MenuStyle.SEP_SHORT);
                lore.add("<yellow>클릭</yellow> <gray>— 요청 취소</gray>");
            }
            case BLOCKS -> {
                lore.add(MenuStyle.SEP_SHORT);
                lore.add("<gray>채팅 · 귓속말이 보이지 않고,</gray>");
                lore.add("<gray>친구 요청 · 파티 초대도 오지 않습니다.</gray>");
                lore.add("<green>클릭</green> <gray>— 차단 해제</gray>");
            }
        }
        return SocialIcons.head(e.uuid(), e.name(), e.online(), lore);
    }

    private ItemStack emptyIcon() {
        String title;
        String hint;
        switch (tab) {
            case FRIENDS -> {
                title = "<yellow>아직 친구가 없습니다</yellow>";
                hint = "<gray>'+ 친구 추가' 로 첫 친구를 만들어 보세요.</gray>";
            }
            case INCOMING -> {
                title = "<gray>받은 요청이 없습니다</gray>";
                hint = "<gray>상대가 요청을 보내면 여기에 표시됩니다.</gray>";
            }
            case OUTGOING -> {
                title = "<gray>보낸 요청이 없습니다</gray>";
                hint = "<gray>요청을 보내면 응답 전까지 여기에 남습니다.</gray>";
            }
            default -> {
                title = "<gray>차단한 플레이어가 없습니다</gray>";
                hint = "<gray>/친구 차단 [닉네임] 으로 차단할 수 있습니다.</gray>";
            }
        }
        return SocialIcons.icon(Material.PAPER, title, MenuStyle.SEP_SHORT, hint);
    }

    private void renderFooter() {
        boolean hasPrev = page > 0;
        boolean hasNext = (page + 1) * PAGE_SIZE < entries.size();
        inventory.setItem(SLOT_PREV, hasPrev
                ? SocialIcons.icon(Material.ARROW, "<yellow>이전 페이지</yellow>",
                        "<gray>이전 페이지로 이동합니다.</gray>")
                : MenuStyle.pane(Material.GRAY_STAINED_GLASS_PANE));
        inventory.setItem(SLOT_NEXT, hasNext
                ? SocialIcons.icon(Material.ARROW, "<yellow>다음 페이지</yellow>",
                        "<gray>다음 페이지로 이동합니다.</gray>")
                : MenuStyle.pane(Material.GRAY_STAINED_GLASS_PANE));

        int totalPages = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int from = entries.isEmpty() ? 0 : page * PAGE_SIZE + 1;
        int to = Math.min(entries.size(), (page + 1) * PAGE_SIZE);
        String tabNote = switch (tab) {
            case FRIENDS -> "<gray>온라인 친구가 위쪽에 먼저 정렬됩니다.</gray>";
            case INCOMING -> "<gray>좌클릭으로 수락, 우클릭으로 거절합니다.</gray>";
            case OUTGOING -> "<gray>상대방이 수락할 때까지 요청이 유지됩니다.</gray>";
            case BLOCKS -> "<gray>클릭하면 차단을 해제합니다.</gray>";
        };
        inventory.setItem(SLOT_PAGE, SocialIcons.icon(Material.PAPER,
                "<gold>페이지 " + (page + 1) + " / " + totalPages + "</gold>",
                MenuStyle.SEP_SHORT,
                "<gray>표시 중 <white>" + (entries.isEmpty() ? "없음" : from + " ~ " + to + " / " + entries.size())
                        + "</white>",
                tabNote));
    }

    // ------------------------------------------------------------------
    // 클릭
    // ------------------------------------------------------------------

    @Override
    public void onClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (event.getClickedInventory() != inventory) return;
        if (busy) return;
        int slot = event.getRawSlot();

        if (slot == SLOT_CLOSE) {
            player.closeInventory();
            player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1f);
            return;
        }
        if (slot >= 0 && slot < Tab.values().length) {
            Tab target = Tab.values()[slot];
            player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, target == tab ? 1f : 1.3f);
            refresh(target, 0);
            return;
        }
        if (slot == 6) {
            Bukkit.getScheduler().runTask(services.plugin(), () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory() == inventory)
                    new RequestSettingsMenu(services.plugin(), player, () -> FriendMenu.open(services, player)).open(player);
            });
            return;
        }
        if (slot == SLOT_ADD) {
            new FriendAddMenu(services, player).open(player);
            player.playSound(player, Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
            return;
        }
        if (slot == SLOT_PREV) {
            if (page > 0) refresh(tab, page - 1);
            return;
        }
        if (slot == SLOT_NEXT) {
            if ((page + 1) * PAGE_SIZE < entries.size()) refresh(tab, page + 1);
            return;
        }

        int index = entryIndex(slot);
        if (index < 0) return;
        int absolute = page * PAGE_SIZE + index;
        if (absolute < 0 || absolute >= entries.size()) return;
        handleEntry(entries.get(absolute), event.isRightClick());
    }

    private void handleEntry(Entry e, boolean rightClick) {
        UUID me = player.getUniqueId();
        switch (tab) {
            case FRIENDS -> {
                if (rightClick) {
                    FriendService.Outcome out = services.friends().remove(player, e.uuid());
                    if (out.success()) {
                        player.sendMessage(SocialText.friend("<white>" + Text.escape(e.name())
                                + "</white><gray>님을 친구 목록에서 삭제했습니다.</gray>"));
                        player.playSound(player, Sound.ENTITY_ITEM_BREAK, 0.6f, 1f);
                    } else {
                        player.sendMessage(SocialText.friend("<red>친구 삭제에 실패했습니다.</red>"));
                    }
                } else {
                    // 파티가 없으면 즉시 만들어 초대한다("클릭 한 번으로 초대").
                    if (services.parties().partyOf(me) == null) {
                        services.parties().create(player);
                    }
                    PartyService.Outcome out = services.parties().invite(player, e.name());
                    player.sendMessage(SocialText.party(partyMessage(out.status(), e.name())));
                    player.playSound(player, out.success() ? Sound.ENTITY_ITEM_PICKUP : Sound.ENTITY_VILLAGER_NO,
                            0.7f, 1.2f);
                }
            }
            case INCOMING -> {
                FriendService.Outcome out = rightClick
                        ? services.friends().deny(player, e.name())
                        : services.friends().accept(player, e.name());
                if (rightClick && out.success()) {
                    player.sendMessage(SocialText.friend("<white>" + Text.escape(e.name())
                            + "</white><gray>님의 요청을 거절했습니다.</gray>"));
                } else if (!out.success()) {
                    player.sendMessage(SocialText.friend("<red>요청을 처리하지 못했습니다. ("
                            + out.status() + ")</red>"));
                }
                player.playSound(player, rightClick ? Sound.ENTITY_VILLAGER_NO : Sound.ENTITY_PLAYER_LEVELUP,
                        0.7f, 1.2f);
            }
            case OUTGOING -> {
                FriendService.Outcome out = services.friends().cancel(player, e.uuid());
                if (out.success()) {
                    player.sendMessage(SocialText.friend("<white>" + Text.escape(e.name())
                            + "</white><gray>님에게 보낸 요청을 취소했습니다.</gray>"));
                    player.playSound(player, Sound.UI_BUTTON_CLICK, 0.7f, 1f);
                }
            }
            case BLOCKS -> {
                FriendService.Outcome out = services.friends().unblock(player, e.uuid());
                if (out.success()) {
                    services.visibility().refreshAll();
                    player.sendMessage(SocialText.friend("<white>" + Text.escape(e.name())
                            + "</white><gray>님의 차단을 해제했습니다.</gray>"));
                    player.playSound(player, Sound.BLOCK_ANVIL_USE, 0.5f, 1.4f);
                }
            }
        }
        refresh(tab, page);
    }

    private static String partyMessage(PartyService.Status status, String target) {
        String name = Text.escape(target == null ? "" : target);
        return switch (status) {
            case OK -> "<white>" + name + "</white><gray>님에게 파티 초대를 보냈습니다.</gray>";
            case TARGET_IN_PARTY -> "<white>" + name + "</white><gray>님은 이미 파티에 속해 있습니다.</gray>";
            case PARTY_FULL -> "<red>파티 인원이 가득 찼습니다.</red>";
            case ALREADY_INVITED -> "<gray>이미 초대를 보낸 상태입니다.</gray>";
            case NOT_LEADER -> "<red>파티장만 초대할 수 있습니다.</red>";
            case NOT_IN_PARTY -> "<red>파티에 속해 있지 않습니다.</red>";
            case NOT_FOUND -> "<red>접속 중인 플레이어를 찾을 수 없습니다.</red>";
            case BLOCKED -> "<red>차단 관계인 플레이어는 초대할 수 없습니다.</red>";
            default -> "<red>초대를 보내지 못했습니다.</red>";
        };
    }

    private int entryIndex(int slot) {
        for (int i = 0; i < ENTRY_SLOTS.length; i++) {
            if (ENTRY_SLOTS[i] == slot) return i;
        }
        return -1;
    }

    private void refresh(Tab newTab, int newPage) {
        busy = true;
        Bukkit.getScheduler().runTask(services.plugin(), () -> {
            if (player.isOnline()) FriendMenu.open(services, player, newTab, newPage);
        });
    }
}
