package com.meteus.npc;

import com.meteus.arena.ArenaService;
import com.meteus.game.FFAManager;
import com.meteus.pot.POTService;
import com.meteus.ranked.RankedService;
import com.meteus.uhc.UHCService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.UUID;

/**
 * 1번 사진 스타일의 로비 NPC 및 홀로그램 타입 정의.
 * - FIELDFIGHT (난투장, 형광 초록 #55FF55)
 * - DUEL (랭크전, 오렌지/골드 #FFAA00)
 * - FFA (연습장, 아쿠아 하늘색 #55FFFF)
 * - POT (POT 아레나, 핑크/퍼플 #FF55FF)
 */
public enum NpcType {

    FIELDFIGHT(
            "FIELDFIGHT",
            "<gradient:#55FF55:#C2FFC2><bold>난투장</bold></gradient>",
            "§a",
            NamedTextColor.GREEN,
            "난투장 (오픈월드 UHC)",
            "ewogICJ0aW1lc3RhbXAiIDogMTc5MzM2NDk2MTQxOSwKICAicHJvZmlsZUlkIiA6ICI0MzA4Y2QyMjkzNWU0OTNmOWM2ZjM2NjkzYzU2YWQ2OCIsCiAgInByb2ZpbGVOYW1lIiA6ICJERVNfMzQ2IiwKICAidGV4dHVyZXMiIDogewogICAgIlNLSU4iIDogewogICAgICAidXJsIiA6ICJodHRwOi8vdGV4dHVyZXMubWluZWNyYWZ0Lm5ldC90ZXh0dXJlLzc4ZGM1ODNmMGIzNzZlMTNlY2YzM2RhYTIzZGVkN2NjODY4ODhlNmRjOTNmNDZmMDUyYjNkYTlkM2VjZmYzYTciCiAgICB9LAogICAgIkNBUEUiIDogewogICAgICAidXJsIiA6ICJodHRwOi8vdGV4dHVyZXMubWluZWNyYWZ0Lm5ldC90ZXh0dXJlLzFkZTIxNDE5MDA5ZGI0ODM5MDBkYTYyOThhMWU2Y2JmOWYxYmMxNTIzYTBkY2RjMTYyNjNmYWIxNTA2OTNlZGQiCiAgICB9CiAgfQp9", // DES_346
            null, null, null // 옷 없이 플레이어 스킨 본체 유지
    ) {
        @Override
        public void execute(Player player, NpcContext ctx) {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            ctx.uhcService().joinUhc(player);
        }

        @Override
        public int getOnlineCount(NpcContext ctx) {
            if (ctx.uhcService() == null || ctx.uhcService().uhcWorld() == null) return 0;
            return ctx.uhcService().uhcWorld().getPlayerCount();
        }
    },

    DUEL(
            "DUEL",
            "<gradient:#FFAA00:#FF5500><bold>랭크전</bold></gradient>",
            "§6",
            NamedTextColor.GOLD,
            "1v1 랭크전",
            "ewogICJ0aW1lc3RhbXAiIDogMTc5MjI0MzA0MjA4OSwKICAicHJvZmlsZUlkIiA6ICIyMTYzNDBjZDIwZmQ0NjhjYmQ1YTNkZTZjNTVlOGJjYyIsCiAgInByb2ZpbGVOYW1lIiA6ICJ2ZW5oaXQiLAogICJ0ZXh0dXJlcyIgOiB7CiAgICAiU0tJTiIgOiB7CiAgICAgICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvM2ZiMGI0NGJiNmU2MTFlYzRkYzQ0Zjg0MDQwMzA1M2U5YmY3MmQ3YWIwMDQwM2RjMDQ4MzE5NTllZWM3ZTA5YyIsCiAgICAgICJtZXRhZGF0YSIgOiB7CiAgICAgICAgIm1vZGVsIiA6ICJzbGltIgogICAgICB9CiAgICB9CiAgfQp9", // venhit
            null, null, null // 옷 없이 플레이어 스킨 본체 유지
    ) {
        @Override
        public void execute(Player player, NpcContext ctx) {
            if (ctx.rankedService() == null) return;
            var wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null && wp.kitRegistry() != null) {
                new com.meteus.gui.RankedKitSelectorMenu(ctx.rankedService(), wp.kitRegistry(), player).open(player);
            } else if (ctx.rankedService().isInQueue(player)) {
                ctx.rankedService().leaveQueue(player);
            } else {
                ctx.rankedService().joinQueue(player);
            }
        }

        @Override
        public int getOnlineCount(NpcContext ctx) {
            if (ctx.rankedService() == null) return 0;
            return ctx.rankedService().getInGameOrQueueCount();
        }
    },

    FFA(
            "FFA",
            "<gradient:#55FFFF:#C2FFFF><bold>연습장</bold></gradient>",
            "§b",
            NamedTextColor.AQUA,
            "1v1 연습장",
            "ewogICJ0aW1lc3RhbXAiIDogMTc5NTA5NjIxNTY4OSwKICAicHJvZmlsZUlkIiA6ICJjZmE4OWY4ZmIwOGQ0ZTY2OGJlYzRiODAwZmI5NjNmYSIsCiAgInByb2ZpbGVOYW1lIiA6ICJOb05hbWVfa3IiLAogICJ0ZXh0dXJlcyIgOiB7CiAgICAiU0tJTiIgOiB7CiAgICAgICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYmNhZjk5ZTU1MTRiMzI4ZDQ0NzNkNWYyNmEwZDVhNDM2NjhmZjU3OGVkNmVjYzY2N2I5YjQyMDJjYjM3OTQzIgogICAgfSwKICAgICJDQVBFIiA6IHsKICAgICAgInVybCIgOiAiaHR0cDovL3RleHR1cmVzLm1pbmVjcmFmdC5uZXQvdGV4dHVyZS8yYzU3OTk2OGM2NGMxNzE5NzQwZmQ4YzJhNDUxNDYxODc5YjIzODAwMjU3NGZjZTQ4ZjdkMWE3YzM2YTFjN2Q0IgogICAgfQogIH0KfQ==", // NoName_kr
            null, null, null // 옷 없이 플레이어 스킨 본체 유지
    ) {
        @Override
        public void execute(Player player, NpcContext ctx) {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
            if (ctx.ffaManager() != null) {
                if (ctx.ffaManager().isSpectating(player)) ctx.ffaManager().toggleSpectate(player);
                ctx.ffaManager().enterPractice(player);
            }
        }

        @Override
        public int getOnlineCount(NpcContext ctx) {
            if (ctx.arenaService() == null || ctx.arenaService().world() == null) return 0;
            return ctx.arenaService().world().getPlayerCount();
        }
    },

    POT(
            "POT",
            "<gradient:#FF55FF:#FFC2FF><bold>POT</bold></gradient>",
            "§d",
            NamedTextColor.LIGHT_PURPLE,
            "POT 아레나",
            "ewogICJ0aW1lc3RhbXAiIDogMTc5MjI0MzA3OTMyMywKICAicHJvZmlsZUlkIiA6ICI5MTgwYThkN2VhYWU0MzAyOGQ3MzYxY2U2MTIxNGM3NCIsCiAgInByb2ZpbGVOYW1lIiA6ICJ0ZXJyeV90YW5lciIsCiAgInRleHR1cmVzIiA6IHsKICAgICJTS0lOIiA6IHsKICAgICAgInVybCIgOiAiaHR0cDovL3RleHR1cmVzLm1pbmVjcmFmdC5uZXQvdGV4dHVyZS9lMjFlNGUxN2QyZjAwMzFkMmI1MjFiNjQ3NDFhYWEyNzZlZmU4NWU4OTgzM2UwMGE3YTdhOTQ0N2M5MjA4NmVhIgogICAgfSwKICAgICJDQVBFIiA6IHsKICAgICAgInVybCIgOiAiaHR0cDovL3RleHR1cmVzLm1pbmVjcmFmdC5uZXQvdGV4dHVyZS8yMzQwYzBlMDNkZDI0YTExYjE1YThiMzNjMmE3ZTllMzJhYmIyMDUxYjI0ODFkMGJhN2RlZmQ2MzVjYTdhOTMzIgogICAgfQogIH0KfQ==", // terry_taner
            null, null, null // 옷 없이 플레이어 스킨 본체 유지
    ) {
        @Override
        public void execute(Player player, NpcContext ctx) {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
            if (ctx.potService() != null) {
                ctx.potService().joinPot(player);
            }
        }

        @Override
        public int getOnlineCount(NpcContext ctx) {
            if (ctx.potService() == null || ctx.potService().potWorld() == null) return 0;
            return ctx.potService().potWorld().getPlayerCount();
        }
    },

    UNDERWATER(
            "UNDERWATER",
            "<gradient:#3399FF:#55FFFF><bold>수중전</bold></gradient>",
            "§b", NamedTextColor.AQUA, "수중전 아레나", "",
            null, null, null
    ) {
        @Override
        public String skinProfileName() { return "r1oe"; }

        @Override
        public void execute(Player player, NpcContext ctx) {
            if (ctx.underwaterService() != null) ctx.underwaterService().join(player);
        }

        @Override
        public int getOnlineCount(NpcContext ctx) {
            var service = ctx.underwaterService();
            return service != null && service.world() != null ? service.world().getPlayerCount() : 0;
        }
    },

    STATS(
            "STATS",
            "<gradient:#FFEB84:#FFB908><bold>내 전적</bold></gradient>",
            "§e",
            NamedTextColor.YELLOW,
            "내 종합 전적",
            "", // 플레이어 본인 스킨
            null, null, null
    ) {
        @Override
        public void execute(Player player, NpcContext ctx) {
            player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.2f);
            var wp = com.meteus.MeteusPlugin.getInstance();
            if (wp != null && wp.guiServices() != null) {
                com.meteus.gui.StatsMenu.open(wp.guiServices(), player);
            }
        }

        @Override
        public int getOnlineCount(NpcContext ctx) {
            return -1;
        }

        /**
         * 홀로그램 타이틀.
         *
         * <p>다른 NPC 는 2~3글자라 MiniMessage 그라데이션이 그럭저럭 보이지만,
         * {@code "내 전적"}은 공백까지 한 칸으로 세어져 색 단차가 어색했다.
         * 공백을 건너뛰고 글자마다 색을 균등 배분해 밝은 크림 → 진한 골드로 떨어지게 한다.</p>
         */
        @Override
        public Component titleComponent() {
            return com.meteus.util.Text.gradient("내 전적", "#FFF4C2", "#FFA21A");
        }

        @Override
        public Component buildOnlineLine(int count) {
            return Component.text("▶ ", NamedTextColor.GOLD)
                    .append(Component.text("클릭하여 전적 확인", NamedTextColor.GRAY));
        }
    };

    private final String id;
    private final String titleText;
    private final String countColorCode;
    private final NamedTextColor themeColor;
    private final String description;
    private final String skinTextureBase64;
    private final Color chestColor;
    private final Color legsColor;
    private final Color bootsColor;

    NpcType(String id, String titleText, String countColorCode, NamedTextColor themeColor,
            String description, String skinTextureBase64,
            Color chestColor, Color legsColor, Color bootsColor) {
        this.id = id;
        this.titleText = titleText;
        this.countColorCode = countColorCode;
        this.themeColor = themeColor;
        this.description = description;
        this.skinTextureBase64 = skinTextureBase64;
        this.chestColor = chestColor;
        this.legsColor = legsColor;
        this.bootsColor = bootsColor;
    }

    public String id() { return id; }
    public String titleText() { return titleText; }
    public String countColorCode() { return countColorCode; }
    public NamedTextColor themeColor() { return themeColor; }
    public String description() { return description; }
    public String skinTextureBase64() { return skinTextureBase64; }

    /**
     * 보는 사람마다 다른 스킨을 보여줘야 하는 타입.
     *
     * <p>전적 NPC 는 "자기 전적"을 보러 오는 NPC 라서, 고정 닉네임 스킨을 쓰면 의미가 없다.
     * 플레이어마다 자기 스킨을 입은 전신 NPC 를 보도록 {@code HubNpc} 가 보는 사람별 엔티티를 따로 띄운다.</p>
     */
    public boolean perViewerSkin() {
        return this == STATS;
    }

    /**
     * 구형 아머스탠드 NPC의 스킨헤드(textures base64)에서 프로필 이름을 뽑아낸다.
     * Citizens SkinTrait.setSkinPersistent(...) 에 그대로 넘길 수 있는 값이며,
     * base64 가 없으면 null (전적 NPC처럼 플레이어별 스킨을 쓰던 자리).
     */
    public String skinProfileName() {
        String cached = cachedSkinName;
        if (cached != null) return cached.isEmpty() ? null : cached;
        String b64 = skinTextureBase64;
        if (b64 == null || b64.isEmpty()) {
            cachedSkinName = "";
            return null;
        }
        String found = null;
        try {
            String json = new String(java.util.Base64.getDecoder().decode(b64), java.nio.charset.StandardCharsets.UTF_8);
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\\\"profileName\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"")
                    .matcher(json);
            if (m.find()) found = m.group(1);
        } catch (Throwable ignored) {}
        cachedSkinName = found != null ? found : "";
        return found;
    }

    private volatile String cachedSkinName;

    public abstract void execute(Player player, NpcContext ctx);
    public abstract int getOnlineCount(NpcContext ctx);

    /**
     * 홀로그램 타이틀 컴포넌트. 기본은 {@link #titleText()} 를 MiniMessage 로 해석하고,
     * 색 배분을 직접 다듬어야 하는 타입(전적 NPC)은 재정의한다.
     */
    public Component titleComponent() {
        return com.meteus.util.Text.auto(titleText);
    }

    public Component buildHologram(int count) {
        return com.meteus.util.Text.auto(titleText)
                .append(Component.newline())
                .append(buildOnlineLine(count));
    }

    public Component buildOnlineLine(int count) {
        return Component.text("온라인: ", NamedTextColor.WHITE)
                .append(Component.text(String.valueOf(count), themeColor));
    }

    public String buildHologramText(int count) {
        return titleText + "\n§f온라인: " + countColorCode + count;
    }

    /**
     * 스킨 머리 아이템.
     *
     * <p>예전에는 프로필 UUID 를 {@code randomUUID()} 로 만들고 이름을 비워 둔 채 textures 속성만
     * 넣었다. 클라이언트/서버 버전에 따라 "이름 없는 프로필"은 스킨 해석에 실패해
     * 스티브 머리로 떨어지는 경우가 있어서, 이제는 textures base64 안에 들어 있는
     * <b>실제 소유자 UUID + 닉네임</b>을 그대로 사용한다.</p>
     *
     * @param skin {@link NpcSkins} 가 해석한 스킨. null 이거나 텍스처가 없으면 기본 머리.
     */
    public ItemStack createHead(NpcSkins.Skin skin) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (skin == null || !skin.hasTexture()) return head;
        head.editMeta(SkullMeta.class, sm -> {
            try {
                UUID profileId = skin.profileId() != null ? skin.profileId() : UUID.randomUUID();
                com.destroystokyo.paper.profile.PlayerProfile profile =
                        org.bukkit.Bukkit.createProfile(profileId, skin.ownerName());
                String signature = skin.signatureOrEmpty();
                profile.setProperty(new com.destroystokyo.paper.profile.ProfileProperty(
                        "textures", skin.textures(), signature.isEmpty() ? null : signature));
                sm.setPlayerProfile(profile);
            } catch (Throwable ignored) {}
        });
        return head;
    }

    /**
     * NPC 몸통(마네킹)에 씌울 스킨 프로필.
     *
     * <p>머리 아이템({@link #createHead})과 <b>같은 textures 데이터</b>를 쓰므로
     * 전적 GUI 의 머리와 로비 NPC 의 몸이 항상 같은 스킨으로 보인다.
     * 스킨이 아직 없으면 null — 호출자는 마네킹 기본 스킨을 그대로 쓴다.</p>
     */
    public io.papermc.paper.datacomponent.item.ResolvableProfile createProfile(NpcSkins.Skin skin) {
        if (skin == null || !skin.hasTexture()) return null;
        try {
            UUID profileId = skin.profileId() != null ? skin.profileId() : UUID.randomUUID();
            com.destroystokyo.paper.profile.PlayerProfile profile = skin.ownerName() != null
                    ? org.bukkit.Bukkit.createProfile(profileId, skin.ownerName())
                    : org.bukkit.Bukkit.createProfile(profileId);
            String signature = skin.signatureOrEmpty();
            profile.setProperty(new com.destroystokyo.paper.profile.ProfileProperty(
                    "textures", skin.textures(), signature.isEmpty() ? null : signature));
            return io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile(profile);
        } catch (Throwable t) {
            return null;
        }
    }

    public ItemStack createChestplate() {
        if (chestColor == null) return null;
        ItemStack item = new ItemStack(Material.LEATHER_CHESTPLATE);
        item.editMeta(LeatherArmorMeta.class, meta -> meta.setColor(chestColor));
        return item;
    }

    public ItemStack createLeggings() {
        if (legsColor == null) return null;
        ItemStack item = new ItemStack(Material.LEATHER_LEGGINGS);
        item.editMeta(LeatherArmorMeta.class, meta -> meta.setColor(legsColor));
        return item;
    }

    public ItemStack createBoots() {
        if (bootsColor == null) return null;
        ItemStack item = new ItemStack(Material.LEATHER_BOOTS);
        item.editMeta(LeatherArmorMeta.class, meta -> meta.setColor(bootsColor));
        return item;
    }

    public static NpcType match(String name) {
        if (name == null) return null;
        String upper = name.trim().toUpperCase();
        return switch (upper) {
            case "FIELDFIGHT", "NANTOU", "UHC", "난투장", "난투" -> FIELDFIGHT;
            case "DUEL", "RANKED", "랭크전", "랭크" -> DUEL;
            case "FFA", "PRACTICE", "연습장", "연습" -> FFA;
            case "POT", "DPOT", "포션" -> POT;
            case "UNDERWATER", "WATER", "수중전", "수중" -> UNDERWATER;
            case "STATS", "STAT", "전적", "내전적", "내 전적" -> STATS;
            default -> null;
        };
    }

    public interface NpcContext {
        UHCService uhcService();
        RankedService rankedService();
        FFAManager ffaManager();
        POTService potService();
        ArenaService arenaService();
        default com.meteus.underwater.UnderwaterService underwaterService() { return null; }
    }
}
