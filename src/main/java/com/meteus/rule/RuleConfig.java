package com.meteus.rule;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RuleConfig {

    private final boolean enabled;
    private final boolean autoOpenGui;
    private final String guiTitle;
    private final boolean kickOnDecline;
    private final String kickMessage;
    private final boolean reopenGuiOnClose;
    private final boolean applyEffects;
    private final int remindIntervalSeconds;

    // Restrictions
    private final boolean blockMovement;
    private final boolean blockBreak;
    private final boolean blockPlace;
    private final boolean blockChat;
    private final boolean blockCommands;
    private final boolean blockDamage;
    private final boolean blockInteract;
    private final boolean blockItemDropPickup;
    private final boolean blockInventoryClick;

    // Allowed commands while pending agreement
    private final Set<String> allowedCommands;

    // Rules text list
    private final List<String> rulesList;

    // Messages
    private final String notAcceptedPrompt;
    private final String agreeButton;
    private final String agreeHover;
    private final String acceptedSuccess;
    private final String alreadyAccepted;
    private final String chatBlocked;
    private final String commandBlocked;
    private final String rulesHeader;
    private final String rulesFooter;

    // Discord
    private final String discordUrl;
    private final String discordMessage;

    // YouTube
    private final String youtubeUrl;
    private final String youtubeMessage;

    public RuleConfig(FileConfiguration c) {
        this.enabled = c.getBoolean("rules.enabled", true);
        this.autoOpenGui = c.getBoolean("rules.auto-open-gui", true);
        this.guiTitle = c.getString("rules.gui-title", "<dark_gray><bold>서버 이용 규칙 동의</bold></dark_gray>");
        this.kickOnDecline = c.getBoolean("rules.kick-on-decline", true);
        this.kickMessage = c.getString("rules.kick-message", "<red>서버 규칙에 동의하지 않아 접속이 종료되었습니다.<newline><gray>다시 접속하여 동의 후 플레이하실 수 있습니다.</gray></red>");
        this.reopenGuiOnClose = c.getBoolean("rules.reopen-gui-on-close", true);
        this.applyEffects = c.getBoolean("rules.apply-effects", true);
        this.remindIntervalSeconds = Math.max(0, c.getInt("rules.remind-interval-seconds", 4));

        this.blockMovement = c.getBoolean("rules.restrictions.block-movement", true);
        this.blockBreak = c.getBoolean("rules.restrictions.block-break", true);
        this.blockPlace = c.getBoolean("rules.restrictions.block-place", true);
        this.blockChat = c.getBoolean("rules.restrictions.block-chat", true);
        this.blockCommands = c.getBoolean("rules.restrictions.block-commands", true);
        this.blockDamage = c.getBoolean("rules.restrictions.block-damage", true);
        this.blockInteract = c.getBoolean("rules.restrictions.block-interact", true);
        this.blockItemDropPickup = c.getBoolean("rules.restrictions.block-item-drop-pickup", true);
        this.blockInventoryClick = c.getBoolean("rules.restrictions.block-inventory-click", true);

        Set<String> cmds = new HashSet<>();
        List<String> listFromCfg = c.getStringList("rules.allowed-commands");
        if (listFromCfg.isEmpty()) {
            cmds.addAll(List.of("동의", "agree", "accept", "규칙동의", "규칙", "rules", "rule", "디스코드", "discord", "dc", "유튜브", "youtube", "yt"));
        } else {
            for (String cmd : listFromCfg) {
                if (cmd == null || cmd.isBlank()) continue;
                String cleaned = cmd.trim().toLowerCase();
                if (cleaned.startsWith("/")) cleaned = cleaned.substring(1);
                cmds.add(cleaned);
            }
            if (cmds.contains("discord") || cmds.contains("디스코드")) {
                cmds.add("dc");
            }
        }
        // 동의 명령어는 설정 목록과 무관하게 항상 허용한다. allowed-commands 를 다른 값으로
        // 덮어쓰면 채팅/GUI 안내로 동의할 수 없어 신규 유저가 영구히 잠긴다.
        cmds.addAll(List.of("동의", "agree", "accept", "규칙동의", "규칙", "rules", "rule"));
        this.allowedCommands = cmds;

        List<String> rules = c.getStringList("rules.list");
        if (rules.isEmpty()) {
            this.rulesList = List.of(
                    "서버에 들어오면 규칙에 동의한 것으로 간주됩니다.",
                    "욕설, 무단홍보, 차별적 발언 등 서버 내 분쟁을 조장할 만한 발언 및 행동은 금지됩니다.",
                    "티밍과 러닝, 트롤링 등 플레이를 고의적으로 방해하고 해치는 행동은 금지됩니다.",
                    "버그를 악용하는 것 또한 금지됩니다. 바로 신고해주십시오.",
                    "핵을 포함한 비인가 프로그램의 사용은 금지됩니다.",
                    "상대방의 동의 없이 지속적으로 공격하는 무단공격은 금지됩니다.",
                    "운영진은 합당한 증거나 이유 없이 합리적 판단을 통해 처벌할 권한이 있습니다."
            );
        } else {
            this.rulesList = new ArrayList<>(rules);
        }

        this.notAcceptedPrompt = c.getString("rules.messages.not-accepted-prompt",
                "<red><bold>서버 규칙에 먼저 동의해야 플레이할 수 있습니다!</bold></red><newline><gray>채팅창에 <yellow>/동의</yellow> 를 입력하거나 아래 버튼을 클릭하세요.</gray>");
        this.agreeButton = c.getString("rules.messages.agree-button",
                "<green><bold>[ ✔ 규칙에 동의하고 시작하기 (클릭) ]</bold></green>");
        this.agreeHover = c.getString("rules.messages.agree-hover",
                "<green>클릭하여 서버 이용 규칙에 동의하고 플레이를 시작합니다.</green>");
        this.acceptedSuccess = c.getString("rules.messages.accepted-success",
                "<green><bold>규칙에 동의하셨습니다. METEUS 서버에 오신 것을 환영합니다!</bold></green>");
        this.alreadyAccepted = c.getString("rules.messages.already-accepted",
                "<yellow>이미 서버 규칙에 동의하셨습니다.</yellow>");
        this.chatBlocked = c.getString("rules.messages.chat-blocked",
                "<red>규칙에 동의한 후 채팅할 수 있습니다. (/동의)</red>");
        this.commandBlocked = c.getString("rules.messages.command-blocked",
                "<red>규칙에 동의한 후 명령어를 사용할 수 있습니다. (/동의)</red>");
        this.rulesHeader = c.getString("rules.messages.rules-header",
                "<gold><bold>━━━━━━━━━━━━━ [ METEUS 서버 규칙 ] ━━━━━━━━━━━━━</bold></gold>");
        this.rulesFooter = c.getString("rules.messages.rules-footer",
                "<gold><bold>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━</bold></gold>");

        this.discordUrl = c.getString("discord.url", "https://discord.gg/E4SjTRDRk");
        this.discordMessage = c.getString("discord.message",
                "<light_purple><bold>METEUS 공식 디스코드</bold></light_purple> <dark_gray>»</dark_gray> <click:open_url:'{url}'><hover:show_text:'<yellow>클릭하여 디스코드 서버로 이동합니다.</yellow>'><aqua><underlined>{url}</underlined></aqua></click>");

        this.youtubeUrl = c.getString("youtube.url", "https://www.youtube.com/@%EC%A7%84%EC%A7%9C%EC%A7%80%EC%9D%B8");
        this.youtubeMessage = c.getString("youtube.message",
                "<red><bold>METEUS 공식 유튜브</bold></red> <dark_gray>»</dark_gray> <click:open_url:'{url}'><hover:show_text:'<yellow>클릭하여 공식 유튜브 채널로 이동합니다.</yellow>'><aqua><underlined>{url}</underlined></aqua></click>");
    }

    public boolean isEnabled() { return enabled; }
    public boolean isAutoOpenGui() { return autoOpenGui; }
    public String getGuiTitle() { return guiTitle; }
    public boolean isKickOnDecline() { return kickOnDecline; }
    public String getKickMessage() { return kickMessage; }
    public boolean isReopenGuiOnClose() { return reopenGuiOnClose; }
    public boolean isApplyEffects() { return applyEffects; }
    public int getRemindIntervalSeconds() { return remindIntervalSeconds; }

    public boolean isBlockMovement() { return blockMovement; }
    public boolean isBlockBreak() { return blockBreak; }
    public boolean isBlockPlace() { return blockPlace; }
    public boolean isBlockChat() { return blockChat; }
    public boolean isBlockCommands() { return blockCommands; }
    public boolean isBlockDamage() { return blockDamage; }
    public boolean isBlockInteract() { return blockInteract; }
    public boolean isBlockItemDropPickup() { return blockItemDropPickup; }
    public boolean isBlockInventoryClick() { return blockInventoryClick; }

    public Set<String> getAllowedCommands() { return allowedCommands; }
    public List<String> getRulesList() { return rulesList; }

    public String getNotAcceptedPrompt() { return notAcceptedPrompt; }
    public String getAgreeButton() { return agreeButton; }
    public String getAgreeHover() { return agreeHover; }
    public String getAcceptedSuccess() { return acceptedSuccess; }
    public String getAlreadyAccepted() { return alreadyAccepted; }
    public String getChatBlocked() { return chatBlocked; }
    public String getCommandBlocked() { return commandBlocked; }
    public String getRulesHeader() { return rulesHeader; }
    public String getRulesFooter() { return rulesFooter; }

    public String getDiscordUrl() { return discordUrl; }
    public String getDiscordMessage() { return discordMessage; }

    public String getYoutubeUrl() { return youtubeUrl; }
    public String getYoutubeMessage() { return youtubeMessage; }
}
