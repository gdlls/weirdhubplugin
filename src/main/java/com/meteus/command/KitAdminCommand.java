package com.meteus.command;

import com.meteus.gui.GuiServices;
import com.meteus.gui.KitAdminMenu;
import com.meteus.kit.Kit;
import com.meteus.kit.KitRegistry;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.stream.Collectors;

public class KitAdminCommand implements BasicCommand {

    private final GuiServices gui;
    private final KitRegistry registry;
    private final com.meteus.arena.ArenaService arena;

    public KitAdminCommand(GuiServices gui, com.meteus.arena.ArenaService arena) {
        this.gui = gui;
        this.registry = gui.kitRegistry();
        this.arena = arena;
    }

    @Override
    public boolean canUse(@NotNull CommandSender sender) {
        return sender.isOp() || sender.hasPermission("meteus.admin");
    }

    @Override
    public String permission() {
        return "meteus.admin";
    }

    @Override
    public void execute(@NotNull CommandSourceStack source, @NotNull String[] args) {
        CommandSender sender = source.getSender();
        if (!sender.isOp() && !sender.hasPermission("meteus.admin")) {
            sender.sendMessage("§cYou do not have permission to use this command.");
            return;
        }

        if (sender instanceof Player player) {
            executeInternal(player, args);
        } else {
            executeInternal(sender, args);
        }
    }

    private void executeInternal(CommandSender sender, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("menu")) {
            if (sender instanceof Player player) {
                new KitAdminMenu(gui, player).open(player);
            } else {
                sender.sendMessage("§cUsage: /kitadmin <menu|create|delete|list|setinv|seticon|setname|setcolor|setradius|setbarrier|setshape|setvoidy|setfloory|setfloorthickness|togglevoidy|toggleundying|toggleshowhp|togglemapdmg|toggleisolation|toggleshape|togglenaturalregen|togglehunger> [args...]");
            }
            return;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("list")) {
            sender.sendMessage("§eKits: §f" + registry.getKits().stream().map(Kit::id).collect(Collectors.joining(", ")));
            return;
        }

        if (sub.equals("prebuildcells")) {
            if (arena == null) {
                sender.sendMessage("§cArenaService 가 초기화되지 않았습니다.");
                return;
            }
            arena.schedulePrebuildAllCells();
            sender.sendMessage("§a[!] 격리 풀 사전 보강을 스케줄에 올렸습니다. (콘솔에서 진행 상황 확인)");
            return;
        }

        if (sub.equals("cellstatus")) {
            if (arena == null) {
                sender.sendMessage("§cArenaService 가 초기화되지 않았습니다.");
                return;
            }
            int total = arena.cellCount();
            int ready = arena.readyCount();
            int occupied = arena.occupiedCount();
            sender.sendMessage("§a[!] 격리 셀 총 상태: 풀=§e" + total + "§a READY=§e" + ready + "§a 점유=§e" + occupied);
            // 킷별 풀 상태 표시
            java.util.Map<String, java.util.List<com.meteus.arena.Cell>> pools = arena.kitPools();
            if (pools.isEmpty()) {
                sender.sendMessage("§7    (킷별 풀: 없음. 격리 ON 킷이 없거나 부트 prebuild 미완료)");
            } else {
                sender.sendMessage("§7    킷별 풀:");
                for (var e : pools.entrySet()) {
                    int poolReady = 0, poolOcc = 0, poolBuilding = 0;
                    for (var c : e.getValue()) {
                        if (c.isOccupied()) poolOcc++;
                        else if (c.isReady()) poolReady++;
                        else poolBuilding++;
                    }
                    sender.sendMessage("§7      - §e" + e.getKey() + "§7: 풀=" + e.getValue().size()
                            + " READY=" + poolReady + " 점유=" + poolOcc + " 빌드중=" + poolBuilding);
                }
            }
            sender.sendMessage("§7    (config: arena.cells-per-isolation-kit / arena.blocks-per-tick / arena.boot-prebuild-stagger-ticks)");
            return;
        }

        if (args.length < 2) {
            sender.sendMessage("§cUsage: /kitadmin " + sub + " <kitId> [args...]");
            return;
        }

        String kitId = args[1];

        if (sub.equals("create")) {
            // GUI 생성 경로와 동일하게 정규화한다. '.' 이 들어간 ID 를 그대로 저장하면
            // kits.yml 에 중첩 섹션이 생겨 재시작 후 킷이 로드되지 않는다.
            String cleanId = kitId.toUpperCase().replaceAll("[^A-Z0-9_]", "");
            if (cleanId.isEmpty()) {
                sender.sendMessage("§c올바른 킷 ID를 입력해주세요 (영문, 숫자, 언더바만 가능).");
                return;
            }
            if (registry.getKit(cleanId) != null) {
                sender.sendMessage("§c이미 존재하는 킷 ID입니다: " + cleanId);
                return;
            }
            Kit kit = new Kit(cleanId);
            registry.registerKit(kit);
            sender.sendMessage("§a[!] 새 킷이 생성되었습니다: §e" + cleanId);
            return;
        }

        Kit kit = registry.getKit(kitId);
        if (kit == null) {
            sender.sendMessage("§c킷을 찾을 수 없습니다: " + kitId);
            return;
        }

        switch (sub) {
            case "delete" -> {
                if (gui != null && gui.ffa() != null) gui.ffa().clearKitForDeleted(kit);
                if (arena != null) arena.dropKitPool(kit);  // 격리 풀이 있으면 먼저 해제 (점유 중 셀은 release 시 빠짐)
                registry.deleteKit(kitId);
                sender.sendMessage("§a[!] 킷 §e" + kitId + "§a(을)를 삭제했습니다.");
            }
            case "setinv" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§c플레이어만 사용할 수 있습니다.");
                    return;
                }
                PlayerInventory inv = player.getInventory();

                ItemStack[] items = new ItemStack[36];
                for (int i = 0; i < 36; i++) {
                    ItemStack item = inv.getItem(i);
                    items[i] = item != null ? item.clone() : null;
                }
                kit.setItems(items);

                ItemStack[] armor = new ItemStack[4];
                ItemStack helmet = inv.getHelmet();
                ItemStack chestplate = inv.getChestplate();
                ItemStack leggings = inv.getLeggings();
                ItemStack boots = inv.getBoots();
                armor[0] = helmet != null ? helmet.clone() : null;
                armor[1] = chestplate != null ? chestplate.clone() : null;
                armor[2] = leggings != null ? leggings.clone() : null;
                armor[3] = boots != null ? boots.clone() : null;
                kit.setArmor(armor);

                ItemStack offHand = inv.getItemInOffHand();
                kit.setOffHand(offHand.getType() != Material.AIR ? offHand.clone() : null);

                registry.saveKits();
                sender.sendMessage("§a[!] 현재 인벤토리(아이템/방어구/오프핸드)를 킷 §e" + kitId + "§a(으)로 저장했습니다.");
            }
            case "seticon" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§c플레이어만 사용할 수 있습니다.");
                    return;
                }
                Material mat = player.getInventory().getItemInMainHand().getType();
                if (mat == Material.AIR) mat = Material.STONE;
                kit.setIcon(mat);
                registry.saveKits();
                sender.sendMessage("§a[!] 킷 §e" + kitId + "§a의 아이콘을 §e" + mat.name() + "§a(으)로 설정했습니다.");
            }
            case "setname" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /kitadmin setname <kitId> <name...>");
                    return;
                }
                String name = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                kit.setDisplayName(name);
                registry.saveKits();
                sender.sendMessage("§a[!] 킷 §e" + kitId + "§a의 표시 이름을 §e'" + name + "'§a(으)로 변경했습니다.");
                gui.ffa().refreshDisplaysForKit(kit);
            }
            case "setcolor" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /kitadmin setcolor <kitId> <color>");
                    return;
                }
                NamedTextColor color = NamedTextColor.NAMES.value(args[2].toLowerCase());
                if (color == null) {
                    sender.sendMessage("§c잘못된 색상입니다. (예: red, blue, gold, light_purple)");
                    return;
                }
                kit.setColor(color);
                registry.saveKits();
                sender.sendMessage("§a[!] 킷 §e" + kitId + "§a의 색상을 §e" + color.toString() + "§a(으)로 설정했습니다.");
                gui.ffa().refreshDisplaysForKit(kit);
            }
            case "setradius" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /kitadmin setradius <kitId> <5~500>");
                    return;
                }
                try {
                    int radius = Integer.parseInt(args[2]);
                    if (radius < 5 || radius > 500) {
                        sender.sendMessage("§c반경은 5~500 사이의 정수여야 합니다.");
                        return;
                    }
                    kit.setIsolationRadius(radius);
                    registry.saveKits();
                    sender.sendMessage("§a[!] 킷 §e" + kitId + "§a의 격리 구역 반경을 §e" + radius + "m§a(으)로 설정했습니다.");
                    rescheduleCellPrebuild(sender, kit);
                } catch (NumberFormatException e) {
                    sender.sendMessage("§c올바른 정수 형식이 아닙니다.");
                }
            }
            case "setbarrier" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /kitadmin setbarrier <kitId> <true|false|on|off|yes|no|1|0>");
                    return;
                }
                Boolean enabled = parseLooseBool(args[2]);
                if (enabled == null) {
                    sender.sendMessage("§c값은 true/false (혹은 on/off, yes/no, 1/0, 한/영: 예/아니오/켜/꺼) 만 가능합니다.");
                    return;
                }
                kit.setBarrierEnabled(enabled);
                registry.saveKits();
                sender.sendMessage("§a[!] 킷 §e" + kitId + "§a의 배리어 벽 생성을 §e" + (enabled ? "ON" : "OFF") + "§a(으)로 설정했습니다.");
                rescheduleCellPrebuild(sender, kit);
            }
            case "setshape" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /kitadmin setshape <kitId> <square|circle>");
                    return;
                }
                String shape;
                if (args[2].equalsIgnoreCase("square") || args[2].equalsIgnoreCase("사각형") || args[2].equalsIgnoreCase("s")) {
                    shape = "SQUARE";
                } else if (args[2].equalsIgnoreCase("circle") || args[2].equalsIgnoreCase("원형") || args[2].equalsIgnoreCase("c")) {
                    shape = "CIRCLE";
                } else {
                    sender.sendMessage("§c모양은 'square'/'circle' (한글: 사각형/원형) 만 가능합니다.");
                    return;
                }
                kit.setArenaShape(shape);
                registry.saveKits();
                String label = "CIRCLE".equals(shape) ? "원형(CIRCLE)" : "사각형(SQUARE)";
                sender.sendMessage("§a[!] 킷 §e" + kitId + "§a의 격리 구역 모양을 §e" + label + "§a(으)로 설정했습니다.");
                rescheduleCellPrebuild(sender, kit);
            }
            case "setvoidy" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /kitadmin setvoidy <kitId> <y|here>  (§6'here' §c= 내 현재 Y§7)");
                    return;
                }
                double y;
                if (args[2].equalsIgnoreCase("here")) {
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage("§c'here' 옵션은 플레이어만 사용 가능합니다.");
                        return;
                    }
                    y = player.getLocation().getY();
                } else {
                    try {
                        y = Double.parseDouble(args[2]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage("§cY좌표는 숫자 또는 'here'만 가능합니다.");
                        return;
                    }
                }
                if (y < -256 || y > 320) {
                    sender.sendMessage("§cY좌표는 -256 ~ 320 사이로 입력해주세요.");
                    return;
                }
                kit.setVoidY(y);
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 추락 탈락 Y좌표가 §e" + y + "§a로 설정되었습니다.");
            }
            case "togglevoidy" -> {
                kit.setVoidEliminationEnabled(!kit.isVoidEliminationEnabled());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 Y좌표 추락 탈락이 §e" + (kit.isVoidEliminationEnabled() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
            }
            case "toggleundying" -> {
                kit.setUndying(!kit.isUndying());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 불사(대미지 무효)가 §e" + (kit.isUndying() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
            }
            case "toggleshowhp", "togglehp" -> {
                kit.setShowHp(!kit.isShowHp());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 네임태그 HP 표시가 §e" + (kit.isShowHp() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
                gui.ffa().refreshDisplaysForKit(kit);
            }
            case "togglemapdmg", "togglemapdamaging" -> {
                kit.setMapDamaging(!kit.isMapDamaging());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 맵 파괴 허용이 §e" + (kit.isMapDamaging() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
            }
            case "toggleisolation" -> {
                boolean wasOn = kit.requiresIsolation();
                kit.setRequiresIsolation(!wasOn);
                registry.saveKits();
                if (kit.requiresIsolation()) {
                    // OFF → ON: 풀 prebuild. 즉시 시작해서 다음 매치 요청 시점에 READY 셀이 잡히도록.
                    int spawned = arena != null ? arena.prebuildForKit(kit) : 0;
                    sender.sendMessage("§a킷 §e" + kitId + "§a의 격리 아레나 필요가 §eON§a(으)로 변경 — 격리 풀 §e"
                            + spawned + "§a개 비동기 빌드 시작.");
                } else {
                    // ON → OFF: 풀 해제. 점유 중이던 셀은 release 시점에 풀에서 빠짐.
                    if (arena != null) arena.dropKitPool(kit);
                    sender.sendMessage("§a킷 §e" + kitId + "§a의 격리 아레나 필요가 §eOFF§a(으)로 변경 — 풀 해제.");
                }
            }
            case "toggleshape" -> {
                String newShape = kit.isCircle() ? "SQUARE" : "CIRCLE";
                kit.setArenaShape(newShape);
                registry.saveKits();
                String label = "CIRCLE".equals(newShape) ? "원형(CIRCLE)" : "사각형(SQUARE)";
                sender.sendMessage("§a[!] 킷 §e" + kitId + "§a의 격리 구역 모양이 §e" + label + "§a(으)로 변경되었습니다.");
                rescheduleCellPrebuild(sender, kit);
            }
            case "toggleunderwater" -> {
                kit.setUnderwater(!kit.isUnderwater());
                registry.saveKits();
                sender.sendMessage("§a[!] 킷 §e" + kitId + "§a의 수중 아레나가 §e" + (kit.isUnderwater() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
                rescheduleCellPrebuild(sender, kit);
            }
            case "togglenaturalregen", "togglenatural", "toggleregen" -> {
                kit.setNaturalRegen(!kit.isNaturalRegen());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 자연 재생이 §e" + (kit.isNaturalRegen() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
            }
            case "togglehunger", "togglehungerlock", "togglelockhunger" -> {
                kit.setHungerLocked(!kit.isHungerLocked());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 배고픔 고정(소모 차단)이 §e" + (kit.isHungerLocked() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
            }
            case "toggleexp", "toggleexpabsorption", "togglefastxp" -> {
                kit.setExpAbsorption(!kit.isExpAbsorption());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 경험치 흡수(빠른 흡수)가 §e" + (kit.isExpAbsorption() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
            }
            case "toggleswap", "toggleattributeswap" -> {
                kit.setAttributeSwap(!kit.isAttributeSwap());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 속성스왑이 §e" + (kit.isAttributeSwap() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
            }
            case "togglestun", "toggleshieldstun" -> {
                kit.setShieldStun(!kit.isShieldStun());
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 방패스턴이 §e" + (kit.isShieldStun() ? "ON" : "OFF") + "§a(으)로 변경되었습니다.");
            }
            case "setfloory" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /kitadmin setfloory <kitId> <y|here>  (§6'here' §c= 내 현재 Y§7, 범위 -60~200)");
                    return;
                }
                double y;
                if (args[2].equalsIgnoreCase("here")) {
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage("§c'here' 옵션은 플레이어만 사용 가능합니다.");
                        return;
                    }
                    y = player.getLocation().getY();
                } else {
                    try {
                        y = Double.parseDouble(args[2]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage("§cY좌표는 숫자 또는 'here'만 가능합니다.");
                        return;
                    }
                }
                if (y < -60 || y > 200) {
                    sender.sendMessage("§c바닥 Y좌표는 -60 ~ 200 사이로 입력해주세요.");
                    return;
                }
                kit.setFloorY((int) Math.round(y));
                registry.saveKits();
                sender.sendMessage("§a킷 §e" + kitId + "§a의 아레나 바닥Y가 §e" + (int) Math.round(y) + "§a로 설정되었습니다.");
                rescheduleCellPrebuild(sender, kit);
            }
            case "setfloorthickness", "setthickness" -> {
                if (args.length < 3) {
                    sender.sendMessage("§cUsage: /kitadmin setfloorthickness <kitId> <1~20>");
                    return;
                }
                try {
                    int t = Integer.parseInt(args[2]);
                    if (t < 1 || t > 20) {
                        sender.sendMessage("§c바닥 두께는 1 ~ 20 사이의 정수여야 합니다.");
                        return;
                    }
                    kit.setFloorThickness(t);
                    registry.saveKits();
                    sender.sendMessage("§a킷 §e" + kitId + "§a의 바닥 두께가 §e" + t + "층§a으로 설정되었습니다.");
                    rescheduleCellPrebuild(sender, kit);
                } catch (NumberFormatException e) {
                    sender.sendMessage("§c올바른 정수 형식을 입력해주세요.");
                }
            }
            default -> sender.sendMessage("§cUnknown subcommand.");
        }
    }

    @Override
    public @NotNull java.util.Collection<String> suggest(@NotNull CommandSourceStack source, @NotNull String[] args) {
        if (args.length <= 1) {
            String current = args.length == 1 ? args[0].toLowerCase() : "";
            java.util.List<String> subs = java.util.List.of("menu", "create", "delete", "setinv", "seticon", "setname", "setcolor", "setvoidy", "togglevoidy", "toggleundying", "toggleshowhp", "togglemapdmg", "toggleisolation", "toggleshape", "toggleunderwater", "togglenaturalregen", "togglehunger", "toggleexp", "toggleswap", "togglestun", "setfloory", "setfloorthickness", "setradius", "setbarrier", "setshape", "list", "prebuildcells", "cellstatus");
            return subs.stream().filter(s -> s.startsWith(current)).toList();
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if (java.util.List.of("delete", "setinv", "seticon", "setname", "setcolor", "setradius", "setbarrier", "setshape", "setvoidy", "togglevoidy", "toggleundying", "toggleshowhp", "togglemapdmg", "toggleisolation", "toggleshape", "toggleunderwater", "togglenaturalregen", "togglehunger", "toggleexp", "toggleswap", "togglestun", "setfloory", "setfloorthickness").contains(sub)) {
                String current = args[1].toLowerCase();
                return registry.getKits().stream()
                        .map(Kit::id)
                        .filter(id -> id.toLowerCase().startsWith(current))
                        .toList();
            }
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("setcolor")) {
            String current = args[2].toLowerCase();
            return NamedTextColor.NAMES.keys().stream()
                    .filter(c -> c.startsWith(current))
                    .toList();
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("setradius")) {
            return java.util.List.of("5", "10", "30", "50", "100", "150", "200");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("setbarrier")) {
            return java.util.List.of("true", "false", "on", "off", "yes", "no", "1", "0");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("setshape")) {
            return java.util.List.of("square", "circle", "사각형", "원형");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("setvoidy")) {
            return java.util.List.of("here", "-64", "-32", "0", "32", "64", "100");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("setfloory")) {
            return java.util.List.of("here", "-60", "-30", "0", "30", "64", "100", "150", "200");
        }
        if (args.length == 3 && (args[0].equalsIgnoreCase("setfloorthickness") || args[0].equalsIgnoreCase("setthickness"))) {
            return java.util.List.of("1", "2", "3", "5", "10", "15", "20");
        }
        return java.util.Collections.emptyList();
    }

    /**
     * 격리 셀 레이아웃에 영향 주는 설정(반경/모양/배리어/바닥Y/두께/격리여부) 변경 후 호출.
     * 새 설정으로 풀 안의 모든 셀을 비동기 재빌드한다. 비점유 셀은 즉시 재빌드, 점유 셀은 config만
     * 동기 갱신(다음 release 후 acquireCell 경로에서 자동 재빌드). 실제 스케줄된 셀 수를 어드민에게 보고.
     */
    private void rescheduleCellPrebuild(CommandSender sender, Kit kit) {
        if (arena == null) return;
        // 격리 OFF인 킷은 풀 자체가 없으므로 별도 동작 불필요.
        if (!kit.requiresIsolation()) {
            sender.sendMessage("§7  → 이 킷은 격리 OFF 상태 — 풀/재빌드 대상이 없습니다.");
            return;
        }
        int touched = arena.rebuildAllCellsForKit(kit);
        if (touched == 0) {
            sender.sendMessage("§7  → 해당 킷의 격리 풀이 비어있거나 모든 셀이 이미 새 설정과 일치 — 재빌드 불필요.");
        } else {
            String shape = kit.isCircle() ? "원형" : "사각형";
            String barrier = kit.isBarrierEnabled() ? "ON" : "OFF";
            sender.sendMessage("§7  → 킷 §e" + kit.id() + "§7의 격리 풀 §e" + touched + "§7개가 새 설정(반경="
                    + kit.isolationRadius() + "m, " + shape + ", 배리어=" + barrier
                    + ", 바닥Y=" + kit.floorY() + ", 두께=" + kit.floorThickness()
                    + ")으로 정렬되도록 백그라운드 재빌드 스케줄됨.");
            sender.sendMessage("§7    (진행 상황/오류는 콘솔 로그에서 확인)");
        }
    }

    /**
     * 다양한 truthy/falsy 표현을 Boolean 으로 파싱.
     * 알 수 없는 값이면 null 반환 → 호출부에서 에러 메시지 출력.
     *  - true 계열: true/on/yes/1/y (+ 한글: 예/켜/활성/온)
     *  - false 계열: false/off/no/0/n (+ 한글: 아니오/꺼/비활성/오프)
     */
    private static Boolean parseLooseBool(String s) {
        if (s == null) return null;
        String v = s.trim().toLowerCase();
        if (v.isEmpty()) return null;
        return switch (v) {
            case "true", "on", "yes", "y", "1", "예", "켜", "켜기", "활성", "온" -> Boolean.TRUE;
            case "false", "off", "no", "n", "0", "아니오", "아니요", "끔", "끄기", "비활성", "오프" -> Boolean.FALSE;
            default -> null;
        };
    }
}

