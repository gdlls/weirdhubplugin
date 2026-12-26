package com.meteus.motd;

import com.meteus.util.Text;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class ImageMotdCommand implements BasicCommand {

    private final ImageMotdService motdService;

    public ImageMotdCommand(ImageMotdService motdService) {
        this.motdService = motdService;
    }

    @Override
    public boolean canUse(@NotNull CommandSender sender) {
        return sender.hasPermission("imagemotd.admin") || sender.hasPermission("meteus.admin") || sender.isOp();
    }

    @Override
    public void execute(@NotNull CommandSourceStack stack, @NotNull String[] args) {
        CommandSender sender = stack.getSender();
        if (!canUse(sender)) {
            sender.sendMessage(Text.mini("<red>이 명령어를 사용할 권한이 없습니다.</red>"));
            return;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "status", "info" -> {
                boolean ready = motdService.isImageMotdReady();
                int count = motdService.getLoadedTileCount();
                boolean generating = motdService.isGenerating();

                sender.sendMessage(Text.mini("<gold>━━━━━━━━━━━━━ [ ImageMOTD 상태 ] ━━━━━━━━━━━━━</gold>"));
                sender.sendMessage(Text.mini("<gray>이미지 배너 상태: " + (ready ? "<green>✔ 정상 활성화됨 (Full Banner Active)</green>" : "<yellow>⚠ 대기 중 (Fallback 텍스트 사용 중)</yellow>") + "</gray>"));
                sender.sendMessage(Text.mini("<gray>로드된 타일 수: <yellow>" + count + " / 66</yellow> (33열 × 2행)</gray>"));
                sender.sendMessage(Text.mini("<gray>지원 클라이언트 프로토콜: <aqua>" + motdService.getMinProtocol() + " ~ " + motdService.getMaxProtocol() + "</aqua> <dark_gray>(773 = 1.21.9, 777 = 26.3)</dark_gray></gray>"));
                sender.sendMessage(Text.mini("<gray>타일 생성 상태: " + (generating ? "<gold>생성 작업 진행 중...</gold>" : "<green>대기 상태</green>") + "</gray>"));
                sender.sendMessage(Text.mini("<gold>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gold>"));
            }
            case "reload" -> {
                motdService.reload();
                sender.sendMessage(Text.mini("<green>[ImageMOTD] 설정 및 MOTD 배너 타일을 다시 불러왔습니다.</green>"));
                if (motdService.isImageMotdReady()) {
                    sender.sendMessage(Text.mini("<green>[ImageMOTD] 66개 타일 이미지 MOTD가 정상 적용되었습니다!</green>"));
                } else {
                    sender.sendMessage(Text.mini("<yellow>[ImageMOTD] 생성된 타일이 없어 기본 Fallback MOTD가 적용되었습니다.</yellow>"));
                }
            }
            case "generate", "gen" -> {
                String key = (args.length > 1) ? args[1] : null;
                motdService.startGeneration(key, sender);
            }
            default -> sendHelp(sender);
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(Text.mini("<gold>━━━━━━━━━━━━━ [ ImageMOTD 명령어 ] ━━━━━━━━━━━━━</gold>"));
        sender.sendMessage(Text.mini("<yellow>/imagemotd status</yellow> <gray>- 현재 이미지 MOTD 타일 및 적용 상태 확인</gray>"));
        sender.sendMessage(Text.mini("<yellow>/imagemotd reload</yellow> <gray>- 설정 및 MOTD 텍스처 파일 다시 로드</gray>"));
        sender.sendMessage(Text.mini("<yellow>/imagemotd generate [apiKey]</yellow> <gray>- MineSkin을 통해 66개 스킨 타일 생성</gray>"));
        sender.sendMessage(Text.mini("<gray>※ 무료 MineSkin API 키는 https://account.mineskin.org 에서 발급받을 수 있습니다.</gray>"));
        sender.sendMessage(Text.mini("<gold>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gold>"));
    }

    @Override
    public @NotNull Collection<String> suggest(@NotNull CommandSourceStack stack, @NotNull String[] args) {
        if (!canUse(stack.getSender())) return List.of();
        if (args.length <= 1) {
            String prefix = args.length == 1 ? args[0].toLowerCase() : "";
            List<String> list = List.of("status", "reload", "generate", "help");
            List<String> result = new ArrayList<>();
            for (String s : list) {
                if (s.startsWith(prefix)) {
                    result.add(s);
                }
            }
            return result;
        }
        return List.of();
    }
}
