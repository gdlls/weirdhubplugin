package com.meteus.data;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

public final class Database {

    private final Logger log;
    private HikariDataSource dataSource;
    /** SQLite 파일 위치. 폴더가 런타임에 사라져도 다음 연결 시점에 다시 만들 수 있도록 보관한다. */
    private volatile java.io.File dbFile;
    /** 저장소를 새로 만들었으면 true — 다음 연결에서 테이블을 다시 만든다. */
    private final java.util.concurrent.atomic.AtomicBoolean schemaPending = new java.util.concurrent.atomic.AtomicBoolean();
    private final Object schemaLock = new Object();
    /** 연결 획득이 실패했을 때 이 시각(ms)까지는 풀을 기다리지 않고 즉시 실패시킨다(로그인 정체 방지). */
    private volatile long failFastUntil;
    private static final long FAIL_FAST_WINDOW_MS = 3_000L;
    /** SQLite의 8개 연결을 읽기 쿼리에 활용하되 CPU 수에 맞춰 쓰레드를 생성하는 공유 풀. */
    private final ThreadPoolExecutor io = createIoExecutor();
    /** 메인 스레드에서 발생하는 단발성 쓰기(킬 로그, 규칙 동의 등)를 순서대로 처리하는 전용 스레드. */
    private final ThreadPoolExecutor writer = createWriterExecutor();

    private static ThreadPoolExecutor createIoExecutor() {
        AtomicInteger threadNumber = new AtomicInteger();
        int threads = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors() / 4));
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                threads, threads, 60L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(2048), task -> {
                    Thread thread = new Thread(task, "Meteus-DBIO-" + threadNumber.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                // A query must never block the tick thread on saturation. CallerRunsPolicy
                // also silently drops tasks after shutdown, leaving CompletableFutures pending forever.
                }, new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private static ThreadPoolExecutor createWriterExecutor() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                1, 1, 60L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8192), task -> {
                    Thread thread = new Thread(task, "Meteus-DBWriter");
                    thread.setDaemon(true);
                    return thread;
                }, (task, pool) -> {
                    if (pool.isShutdown()) {
                        throw new java.util.concurrent.RejectedExecutionException("Meteus DB writer is shut down");
                    }
                    // Preserve single-writer FIFO order when saturated instead of running a
                    // second SQLite writer on the submitting thread.
                    boolean interrupted = false;
                    while (true) {
                        try {
                            pool.getQueue().put(task);
                            break;
                        } catch (InterruptedException ignored) {
                            interrupted = true;
                        }
                    }
                    if (interrupted) Thread.currentThread().interrupt();
                    if (pool.isShutdown() && pool.remove(task)) {
                        throw new java.util.concurrent.RejectedExecutionException("Meteus DB writer shut down while enqueueing");
                    }
                });
        return executor;
    }

    public Database(Logger log) {
        this.log = log;
    }

    public void init(String absolutePath) {
        try {

            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("SQLite driver missing", e);
        }

        this.dbFile = new java.io.File(absolutePath).getAbsoluteFile();
        ensureStorage();
        schemaPending.set(false);

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + this.dbFile.getAbsolutePath());
        config.setDriverClassName("org.sqlite.JDBC");
        config.setPoolName("meteus-SQLite");
        config.setMaximumPoolSize(8);
        config.setMinimumIdle(2);
        // 접속(pre-login) 경로가 여러 번 연달아 DB를 기다리므로 길게 기다리면 클라이언트가
        // "암호화 중"에서 멈춘 채 타임아웃된다. 짧게 실패시키고 호출자가 기본값으로 진행한다.
        config.setConnectionTimeout(3_000);
        config.setIdleTimeout(600_000);
        config.setMaxLifetime(1_800_000);
        config.addDataSourceProperty("journal_mode", "WAL");
        config.addDataSourceProperty("synchronous", "NORMAL");
        config.addDataSourceProperty("temp_store", "memory");
        config.addDataSourceProperty("busy_timeout", "5000");

        config.setInitializationFailTimeout(-1); // 풀 생성 자체는 실패하지 않게 한다(연결은 요청 시 재시도)
        dataSource = new HikariDataSource(config);
        createTables();
    }

    /**
     * DB 폴더/파일이 사라졌다면 다시 만든다. SQLite 는 폴더가 없으면 연결 자체를 열지 못하고,
     * 그 상태로는 모든 조회가 풀 타임아웃까지 기다리다 실패한다.
     *
     * @return 저장소를 새로 만들었으면 true
     */
    private boolean ensureStorage() {
        java.io.File file = dbFile;
        if (file == null) return false;
        java.io.File parent = file.getParentFile();
        boolean recreated = false;
        if (parent != null && !parent.isDirectory()) {
            if (parent.mkdirs() || parent.isDirectory()) {
                log.severe("[meteus] 데이터 폴더가 없어 다시 생성했습니다: " + parent.getAbsolutePath());
                recreated = true;
            } else {
                log.severe("[meteus] 데이터 폴더를 만들 수 없습니다: " + parent.getAbsolutePath());
                return false;
            }
        }
        if (recreated || !file.exists()) {
            schemaPending.set(true);
            HikariDataSource ds = dataSource;
            if (ds != null) {
                try {
                    // 삭제된 파일의 낡은 핸들을 쥔 연결은 버리고 새로 연다.
                    if (ds.getHikariPoolMXBean() != null) ds.getHikariPoolMXBean().softEvictConnections();
                } catch (Throwable ignored) {}
            }
        }
        return recreated;
    }

    private void createTables() {
        try (Connection conn = dataSource.getConnection()) {
            createTables(conn);
        } catch (SQLException e) {
            log.severe("[Meteus] Failed to create tables: " + e.getMessage());
        }
    }

    private void createTables(Connection conn) throws SQLException {
        try (Statement st = conn.createStatement()) {
            // 각 DDL을 독립 실행한다. 하나가 실패해도 나머지 테이블/인덱스가 생성되도록.
            exec(st, """
                CREATE TABLE IF NOT EXISTS player_stats (
                    uuid TEXT PRIMARY KEY,
                    name TEXT,
                    kills INTEGER DEFAULT 0,
                    deaths INTEGER DEFAULT 0,
                    current_killstreak INTEGER DEFAULT 0,
                    best_killstreak INTEGER DEFAULT 0,
                    first_join INTEGER DEFAULT 1,
                    default_goal INTEGER DEFAULT 1,
                    kit_layouts TEXT DEFAULT ''
                )
            """, true);
            exec(st, "ALTER TABLE player_stats ADD COLUMN default_goal INTEGER DEFAULT 1", false);
            // 구버전 DB에 컬럼이 없으면 SELECT * 로드에서 getString("kit_layouts")가 실패해 전원 로드 실패가 된다.
            exec(st, "ALTER TABLE player_stats ADD COLUMN kit_layouts TEXT DEFAULT ''", false);
            exec(st, """
                CREATE TABLE IF NOT EXISTS match_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    winner_uuid TEXT,
                    winner_name TEXT,
                    loser_uuid TEXT,
                    loser_name TEXT,
                    kit TEXT,
                    ts INTEGER
                )
            """, true);
            exec(st, """
                CREATE TABLE IF NOT EXISTS player_custom_kits (
                    uuid TEXT,
                    kit_id TEXT,
                    preset_index INTEGER,
                    name TEXT,
                    data TEXT,
                    is_active INTEGER DEFAULT 0,
                    PRIMARY KEY (uuid, kit_id, preset_index)
                )
            """, true);
            exec(st, "ALTER TABLE player_custom_kits ADD COLUMN is_active INTEGER DEFAULT 0", false);
            exec(st, """
                CREATE TABLE IF NOT EXISTS rules_accepted (
                    uuid TEXT PRIMARY KEY,
                    name TEXT,
                    accepted_at INTEGER
                )
            """, true);
            exec(st, """
                CREATE TABLE IF NOT EXISTS kill_log (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    killer_uuid TEXT,
                    killer_name TEXT,
                    victim_uuid TEXT,
                    streak INTEGER DEFAULT 1,
                    ts INTEGER
                )
            """, true);
            // === 친구 / 차단 ===
            // friend_links 는 항상 uuid_a < uuid_b 로 정규화해 저장한다(대칭 관계의 중복 행 방지).
            exec(st, """
                CREATE TABLE IF NOT EXISTS friend_links (
                    uuid_a TEXT NOT NULL,
                    uuid_b TEXT NOT NULL,
                    name_a TEXT,
                    name_b TEXT,
                    since INTEGER DEFAULT 0,
                    PRIMARY KEY (uuid_a, uuid_b)
                )
            """, true);
            // 친구 요청은 수락/거절/만료 전까지 유지되므로 오프라인 상태에서 보낸 요청도 로그인 시 보인다.
            exec(st, """
                CREATE TABLE IF NOT EXISTS friend_requests (
                    from_uuid TEXT NOT NULL,
                    from_name TEXT,
                    to_uuid TEXT NOT NULL,
                    to_name TEXT,
                    ts INTEGER DEFAULT 0,
                    PRIMARY KEY (from_uuid, to_uuid)
                )
            """, true);
            exec(st, """
                CREATE TABLE IF NOT EXISTS player_blocks (
                    uuid TEXT NOT NULL,
                    name TEXT,
                    blocked_uuid TEXT NOT NULL,
                    blocked_name TEXT,
                    ts INTEGER DEFAULT 0,
                    PRIMARY KEY (uuid, blocked_uuid)
                )
            """, true);
            // === 랭크 / 채팅 금지 ===
            // 랭크는 구매 경로가 없고 /setrank 로만 지급된다. op_granted 는 "이 플러그인이 준 OP" 표식으로,
            // 랭크가 내려갔을 때 그 OP 만 회수하기 위해 남긴다(서버에 직접 등록한 운영자 OP 보호).
            exec(st, """
                CREATE TABLE IF NOT EXISTS player_ranks (
                    uuid TEXT PRIMARY KEY,
                    name TEXT,
                    rank TEXT NOT NULL DEFAULT 'DEFAULT',
                    op_granted INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL DEFAULT 0,
                    updated_by TEXT
                )
            """, true);
            exec(st, """
                CREATE TABLE IF NOT EXISTS chat_mutes (
                    uuid TEXT PRIMARY KEY,
                    name TEXT,
                    until INTEGER NOT NULL,
                    reason TEXT,
                    staff_name TEXT,
                    created_at INTEGER NOT NULL DEFAULT 0
                )
            """, true);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_chat_mutes_until ON chat_mutes(until)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_player_ranks_rank ON player_ranks(rank)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_player_stats_name ON player_stats(name)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_friend_links_b ON friend_links(uuid_b)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_friend_requests_to ON friend_requests(to_uuid)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_player_blocks_blocked ON player_blocks(blocked_uuid)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_match_winner ON match_history(winner_uuid)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_match_loser ON match_history(loser_uuid)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_match_winner_ts ON match_history(winner_uuid, ts DESC)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_match_loser_ts ON match_history(loser_uuid, ts DESC)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_custom_kits_uuid ON player_custom_kits(uuid)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_kill_log_ts ON kill_log(ts DESC)", false);
            exec(st, "CREATE INDEX IF NOT EXISTS idx_kill_log_killer ON kill_log(killer_uuid, ts DESC)", false);
        }
    }

    private void exec(Statement st, String sql, boolean required) {
        try {
            st.execute(sql);
        } catch (SQLException e) {
            if (required) {
                log.severe("[Meteus] DDL failed: " + e.getMessage());
            }
            // optional: 이미 존재하는 컬럼/인덱스 등은 무시.
        }
    }

    public boolean hasAcceptedRules(java.util.UUID uuid) {
        Boolean res = checkAcceptedRules(uuid);
        return Boolean.TRUE.equals(res);
    }

    /** @return true/false if DB read succeeded, or {@code null} on transient SQL error. */
    public Boolean checkAcceptedRules(java.util.UUID uuid) {
        if (uuid == null) return Boolean.FALSE;
        String sql = "SELECT 1 FROM rules_accepted WHERE uuid = ? LIMIT 1";
        try (Connection conn = getConnection();
             java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            log.warning("[Meteus] Failed to check rules_accepted for " + uuid + ": " + e.getMessage());
            return null;
        }
    }

    public void setRulesAccepted(java.util.UUID uuid, String name, long ts) {
        if (uuid == null) return;
        String sql = "INSERT OR REPLACE INTO rules_accepted (uuid, name, accepted_at) VALUES (?, ?, ?)";
        try (Connection conn = getConnection();
             java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name != null ? name : "");
            ps.setLong(3, ts);
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warning("[Meteus] Failed to save rules_accepted for " + uuid + ": " + e.getMessage());
        }
    }

    public void removeRulesAccepted(java.util.UUID uuid) {
        if (uuid == null) return;
        String sql = "DELETE FROM rules_accepted WHERE uuid = ?";
        try (Connection conn = getConnection();
             java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            log.warning("[Meteus] Failed to delete rules_accepted for " + uuid + ": " + e.getMessage());
        }
    }

    public Connection getConnection() throws SQLException {
        long now = System.currentTimeMillis();
        if (now < failFastUntil) {
            throw new SQLException("meteus-SQLite - database temporarily unavailable (fail-fast)");
        }
        ensureStorage();
        try {
            Connection conn = dataSource.getConnection();
            failFastUntil = 0L;
            if (schemaPending.get()) {
                synchronized (schemaLock) {
                    if (schemaPending.get()) {
                        try {
                            createTables(conn);
                            schemaPending.set(false);
                        } catch (Throwable t) {
                            log.warning("[meteus] 테이블 재생성 실패: " + t);
                        }
                    }
                }
            }
            return conn;
        } catch (SQLException e) {
            failFastUntil = System.currentTimeMillis() + FAIL_FAST_WINDOW_MS;
            throw e;
        }
    }

    public ExecutorService ioExecutor() {
        return this.io;
    }

    /** SQLite has one writer; serialize player snapshot writes with all other write operations. */
    public Executor writerExecutor() {
        return this.writer;
    }

    public void recordKill(java.util.UUID killerUuid, String killerName, java.util.UUID victimUuid, int streak) {
        if (killerUuid == null) return;
        try (Connection conn = getConnection()) {
            recordKill(conn, killerUuid, killerName, victimUuid, streak);
        } catch (SQLException e) {
            log.warning("[Meteus] Failed to record kill for " + killerUuid + ": " + e.getMessage());
        }
    }

    void recordKill(Connection conn, java.util.UUID killerUuid, String killerName, java.util.UUID victimUuid, int streak) throws SQLException {
        if (killerUuid == null) return;
        long now = System.currentTimeMillis();
        String sql = "INSERT INTO kill_log(killer_uuid, killer_name, victim_uuid, streak, ts) VALUES(?, ?, ?, ?, ?)";
        try (java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, killerUuid.toString());
            ps.setString(2, killerName != null ? killerName : "알 수 없음");
            ps.setString(3, victimUuid != null ? victimUuid.toString() : "");
            ps.setInt(4, streak);
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    /** {@link #recordKill}를 DB 전용 스레드에서 실행한다(메인 스레드 블로킹 방지). */
    public void recordKillAsync(java.util.UUID killerUuid, String killerName, java.util.UUID victimUuid, int streak) {
        runAsync(() -> recordKill(killerUuid, killerName, victimUuid, streak));
    }

    /** 단발성 쓰기를 DB 전용 스레드에 순서대로 넣는다. 종료 중(풀 생존 시)에만 호출 스레드에서 실행한다. */
    public void runAsync(Runnable task) {
        if (task == null) return;
        Runnable safeTask = () -> {
            try {
                task.run();
            } catch (Throwable t) {
                log.warning("[Meteus] async DB task failed: " + t);
            }
        };
        try {
            writer.execute(safeTask);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            if (writer.isShutdown()) {
                if (dataSource != null && !dataSource.isClosed()) {
                    safeTask.run();
                }
                return;
            }
            throw e;
        }
    }

    public void close() {
        io.shutdown();
        try {
            if (!io.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS)) {
                log.warning("[Meteus] DB query workers did not finish in time; interrupting remaining reads.");
                io.shutdownNow();
                io.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            io.shutdownNow();
            Thread.currentThread().interrupt();
        }
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)) {
                log.warning("[Meteus] DB writer did not finish in time — interrupting remaining writes.");
                writer.shutdownNow();
                writer.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            writer.shutdownNow();
            Thread.currentThread().interrupt();
        }
        if (dataSource != null) dataSource.close();
    }
}
