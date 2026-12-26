package com.meteus.npc;

import org.bukkit.plugin.Plugin;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * NPC 스킨 데이터 검증 (서버 없이 실행).
 *
 * <p>스킨이 "적용되지 않는" 사고는 대부분 (1) textures base64 가 깨졌거나
 * (2) 어떤 NPC 에 스킨 소스 자체가 없는 경우다. 둘 다 순수 함수로 확인할 수 있어서
 * 빌드 과정에서 자동 검증한다.</p>
 */
public final class NpcSkinTest {

    private NpcSkinTest() {}

    public static void main(String[] args) {
        List<String> failures = new ArrayList<>();
        int checked = 0;

        for (NpcType type : NpcType.values()) {
            String base64 = type.skinTextureBase64();
            if (base64 == null || base64.isBlank()) {
                // 전적(STATS) NPC: 고정 스킨 대신 "보는 사람 자기 스킨"을 쓴다 (정상).
                String note = type.perViewerSkin()
                        ? "플레이어별(본인) 스킨 — 내장 데이터 없음(정상)"
                        : "내장 스킨 없음 (config.yml npc.skins." + type.name() + " 필요)";
                System.out.println("[NPC-SKIN] " + type.name() + ": " + note);
                continue;
            }
            checked++;
            NpcSkins.Skin skin = NpcSkins.parse(base64, type.skinProfileName());
            if (skin == null) {
                failures.add(type.name() + ": base64 디코드 실패");
                continue;
            }
            if (!skin.hasTexture()) failures.add(type.name() + ": textures 값이 비었음");
            if (skin.ownerName() == null || skin.ownerName().isBlank()) failures.add(type.name() + ": profileName 파싱 실패");
            if (skin.profileId() == null) failures.add(type.name() + ": profileId 파싱 실패");
            if (!NpcSkins.hasTexturesJson(base64)) failures.add(type.name() + ": textures JSON 검증 실패");
            if (!skin.signatureOrEmpty().isEmpty()) failures.add(type.name() + ": 내장 스킨 서명은 비어 있어야 함");
            System.out.println("[NPC-SKIN] " + type.name() + ": " + skin.ownerName() + " / " + skin.profileId()
                    + " / " + skin.textures().length() + "자");
        }

        // 깨진 입력은 "실패"가 아니라 "스킨 없음"(null) 으로 처리되어야 서버가 뜬다.
        if (NpcSkins.parse(null, "x") != null) failures.add("null base64 가 스킨으로 파싱됨");
        if (NpcSkins.parse("", "x") != null) failures.add("빈 base64 가 스킨으로 파싱됨");
        if (NpcSkins.parse("!!!not-base64!!!", "x") != null) failures.add("깨진 base64 가 스킨으로 파싱됨");
        if (NpcSkins.parse("bm90IGpzb24=", "x") != null) failures.add("textures 없는 JSON 이 스킨으로 파싱됨");
        if (NpcSkins.hasTexturesJson("bm90IGpzb24=")) failures.add("textures 없는 JSON 이 검증을 통과함");

        // Mojang 은 UUID 를 대시 없이 준다 — 왕복 변환이 유지되어야 한다.
        UUID sample = UUID.fromString("4308cd22-935e-493f-9c6f-36693c56ad68");
        if (!sample.equals(NpcSkins.parseUuid(NpcSkins.undash(sample)))) failures.add("UUID 대시 변환 왕복 실패");
        if (NpcSkins.parseUuid(null) != null) failures.add("null UUID 가 파싱됨");
        if (NpcSkins.parseUuid("garbage") != null) failures.add("깨진 UUID 가 파싱됨");

        citizensApiDoesNotHideMannequin(failures);

        System.out.println("[NPC-SKIN] 내장 스킨 " + checked + "개 검증, 실패 " + failures.size() + "건");
        if (!failures.isEmpty()) {
            for (String failure : failures) System.out.println("[NPC-SKIN] FAIL " + failure);
            System.exit(1);
        }
        System.out.println("[NPC-SKIN] OK");
    }

    /** init 과 create 가 부르는 결정. API 로드는 스폰된 본체가 아니다. */
    @SuppressWarnings("unchecked")
    private static void citizensApiDoesNotHideMannequin(List<String> failures) {
        try {
            File dir = new File(System.getProperty("java.io.tmpdir"), "npc-mannequin-test");
            Plugin plugin = (Plugin) Proxy.newProxyInstance(NpcSkinTest.class.getClassLoader(), new Class<?>[]{Plugin.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getDataFolder" -> dir;
                        case "getName" -> "meteus";
                        case "hashCode" -> 1;
                        case "equals" -> proxy == args[0];
                        default -> null;
                    });
            NpcService service = new NpcService(plugin, null, null, null, null, null, null);
            HubNpc npc = new HubNpc(plugin, null, "stats", NpcType.STATS, null);
            Field npcs = NpcService.class.getDeclaredField("npcs");
            npcs.setAccessible(true);
            ((Map<String, HubNpc>) npcs.get(service)).put(npc.id(), npc);
            Field wanted = HubNpc.class.getDeclaredField("fallbackWanted");
            wanted.setAccessible(true);
            if (!wanted.getBoolean(npc)) failures.add("마네킹 기본값이 켜져 있어야 한다");
            service.keepMannequinUntilCitizensBody(true);
            if (!wanted.getBoolean(npc)) failures.add("Citizens API 로드가 마네킹을 끄면 안 된다");
            service.keepMannequinUntilCitizensBody(false);
            if (!wanted.getBoolean(npc)) failures.add("Citizens 가 없으면 마네킹이 켜져 있어야 한다");
        } catch (ReflectiveOperationException e) {
            failures.add("마네킹 폴백 검증 실패: " + e);
        }
    }
}
