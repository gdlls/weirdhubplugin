plugins {
    java
}

group = "com.meteus"
version = "1.0.0"

repositories {
    mavenLocal()
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Paper API 1.21.11 (단일 타겟)
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")

    // Runtime libraries are downloaded by MeteusLoader (Paper PluginLoader +
    // MavenLibraryResolver), so they are compileOnly here — no fat jar / shading.
    compileOnly("com.zaxxer:HikariCP:5.1.0")
    compileOnly("org.xerial:sqlite-jdbc:3.45.1.0")

    testImplementation("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    // RankedSystemTest의 SQLite 저장소 통합 테스트용 (런타임은 MeteusLoader가 내려받음)
    testImplementation("com.zaxxer:HikariCP:5.1.0")
    testImplementation("org.xerial:sqlite-jdbc:3.45.1.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.2")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 21
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
}

tasks.test {
    dependsOn("verifyBattleFlow", "verifyCombatAndDuel", "verifyRanked", "verifyDataLayer", "verifySocial", "verifyRanks", "verifyNpcSkins", "verifyLobbyLaunchPad", "verifyChallengerM1", "verifyChallengerM2", "verifyChallengerM2Combat", "verifyTier5GuiAdversarial", "verifyTier5DataCombat", "verifyVanillaKitEditor", "verifyM2Optimizations", "verifyChallengerM2Stress", "verifyChallengerM2Focus", "verifyMatchSpawns")
    enabled = false // Gradle test-worker ClassNotFoundException workaround on Windows unicode paths
}

tasks.named<ProcessResources>("processResources") {
    filteringCharset = "UTF-8"
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("paper-plugin.yml") {
        expand(props)
    }
}

tasks.register<JavaExec>("verifyMatchSpawns") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.game.MatchSpawnsTest")
}

tasks.register<JavaExec>("verifyBattleFlow") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.battle.BattleFlowTest")
}

tasks.register<JavaExec>("verifySocialMenus") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.gui.SocialMenuFlowTest")
}

tasks.test { dependsOn("verifySocialMenus") }

tasks.register<JavaExec>("verifyLobbyLaunchPad") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.lobby.LobbyLaunchPadTest")
}

tasks.register<JavaExec>("verifyCombatAndDuel") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.CombatAndDuelTest")
}

tasks.register<JavaExec>("verifyRanked") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.RankedSystemTest")
}

tasks.register<JavaExec>("verifyDataLayer") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.DataLayerTest")
}

tasks.register<JavaExec>("verifySocial") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.SocialFeatureTest")
}

// 랭크 계층/지급 규칙/채팅 금지 기간/DB 스키마 회귀 테스트
tasks.register<JavaExec>("verifyRanks") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.RankStaffTest")
}

// 로비 NPC 스킨(textures base64) 파싱/캐시 포맷 검증 — 서버 없이 순수 함수만 확인
tasks.register<JavaExec>("verifyNpcSkins") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.npc.NpcSkinTest")
}

// 바닐라/크리스탈 킷 에디터 4계층 E2E 테스트 스위트
tasks.register<JavaExec>("verifyVanillaKitEditor") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.VanillaKitEditorTest")
}

// Milestone 1 Challenger 2 Adversarial Stress Suite
tasks.register<JavaExec>("verifyChallengerM1") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.ChallengerM1Test")
}

// Milestone 2 Challenger Adversarial Serialization & Shulker Test Suite
tasks.register<JavaExec>("verifyChallengerM2") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.ChallengerM2SerializationTest")
}

// Milestone 2 Challenger 2 Adversarial Database & Combat Test Suite
tasks.register<JavaExec>("verifyChallengerM2Combat") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.ChallengerM2DatabaseCombatTest")
}

// Milestone 3 / Tier 5 Adversarial Coverage & Hardening Suite (Challenger 1 GUI)
tasks.register<JavaExec>("verifyTier5GuiAdversarial") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.Tier5GuiAdversarialTest")
}

// Milestone 3 / Tier 5 Adversarial Coverage & Hardening Suite (Challenger 2 Data & Combat)
tasks.register<JavaExec>("verifyTier5DataCombat") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.Tier5DataCombatAdversarialTest")
}

// Milestone 2 Full-Spectrum Optimization Verification Suite
tasks.register<JavaExec>("verifyM2Optimizations") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.M2OptimizationTestSuite")
}

// Milestone 2 Empirical Challenger Adversarial Stress Suite
tasks.register<JavaExec>("verifyChallengerM2Stress") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.ChallengerM2OptimizationStressTest")
}

// Milestone 2 Empirical Challenger 2 Focused Suite (Features 9, 7, 6)
tasks.register<JavaExec>("verifyChallengerM2Focus") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.test.ChallengerM2FocusTest")
}

// 랭크 시스템 파라미터 튜닝용 시뮬레이션 (실제 클래스로 분포/정확도/안정성 지표 출력)
tasks.register<JavaExec>("rankedSimulation") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.RankedSimulation")
}

// Request input lifecycle and combat presentation regressions.
tasks.register<JavaExec>("verifyRequestPresentation") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.gui.RequestAndPresentationTest")
}
tasks.test { dependsOn("verifyRequestPresentation") }

tasks.register<JavaExec>("verifyPaperCompatibility") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.meteus.PaperCompatibilityTest")
}
tasks.test { dependsOn("verifyPaperCompatibility") }
