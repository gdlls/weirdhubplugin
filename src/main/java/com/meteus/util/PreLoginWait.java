package com.meteus.util;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * pre-login(비동기 로그인 스레드)에서 DB 로드를 기다릴 때 쓰는 상한 있는 대기.
 *
 * <p>접속 경로는 로드를 여러 번 연달아 기다린다. 각각이 무한정(또는 풀 타임아웃까지) 기다리면
 * 합산 시간이 클라이언트 로그인 제한(약 30초)을 넘겨 "암호화 중"에서 멈춘 채 끊긴다.
 * 여기서 실패/지연되면 기본값으로 진행하고 입장 시 다시 로드한다.</p>
 */
public final class PreLoginWait {

    /** 로드 하나당 pre-login 에서 기다리는 최대 시간. */
    public static final long MAX_WAIT_MILLIS = 3_000L;

    private PreLoginWait() {}

    /** @return 정상 완료되면 true, 실패/시간 초과면 false(예외는 던지지 않는다). */
    public static boolean await(CompletableFuture<?> future, Logger log, String what) {
        if (future == null) return true;
        try {
            future.get(MAX_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Throwable t) {
            if (log != null) {
                String detail = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                log.log(Level.WARNING, "[meteus] pre-login 로드 건너뜀 (" + what + "): " + detail);
            }
            return false;
        }
    }
}
