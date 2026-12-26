package com.meteus.ranked;

import java.util.List;

/**
 * Glicko-2 (Glickman, 2013) 순수 계산기. 상태를 갖지 않는다.
 *
 * <p>판 단위 갱신에 맞게, 표준 알고리즘의 "기간당 RD 증가" 단계(φ* = √(φ² + σ'²))를
 * 직전 경기 이후 경과한 기간 수 t에 비례시켜 φ* = √(φ² + t·σ'²)로 적용한다.
 * 같은 기간 안에서 여러 판을 한 번에 처리하려면 {@link #updatePeriod}에 t = 1을 넘기면
 * 논문 예제와 동일한 결과가 나온다.
 */
public final class Glicko2 {

    /** Glicko ↔ Glicko-2 스케일 변환 상수 (400 / ln 10). */
    public static final double SCALE = 173.7178;
    private static final double CONVERGENCE = 1e-6;
    private static final int MAX_ITERATIONS = 100;

    private Glicko2() {}

    public record Rating(double rating, double rd, double volatility) {}

    /** 한 기간 안의 상대 한 명과의 결과. score: 1 승, 0 패. */
    public record Result(double opponentRating, double opponentRd, double score) {}

    public record Params(double tau, double minRd, double maxRd, double periodsPerDay) {}

    /** 경과일 동안 비활동으로 커진 현재 RD. */
    public static double currentRd(double rd, double volatility, double elapsedDays, Params p) {
        double t = Math.max(0.0, elapsedDays) * p.periodsPerDay();
        double phi = rd / SCALE;
        double grown = SCALE * Math.sqrt(phi * phi + volatility * volatility * t);
        return Math.min(p.maxRd(), Math.max(rd, grown));
    }

    /** self가 opponent를 이길 기대 확률 (상대 RD 반영). */
    public static double expected(double rating, double opponentRating, double opponentRd) {
        double mu = (rating - 1500.0) / SCALE;
        double muJ = (opponentRating - 1500.0) / SCALE;
        return e(mu, muJ, g(opponentRd / SCALE));
    }

    /**
     * 한 판 갱신. 두 선수 모두 경기 전 스냅샷으로 각각 호출해야 한다.
     *
     * @param selfElapsedDays 직전 경기 후 경과일 (첫 경기면 0)
     * @param opponentCurrentRd 상대의 경과 시간 반영 RD ({@link #currentRd})
     * @param multiplier 레이팅 변화량 배율 (점수차/반복 대전 감쇄). RD/변동성 갱신에는 영향 없음
     */
    public static Rating update(Rating self, double selfElapsedDays, double opponentRating, double opponentCurrentRd,
                                double score, double multiplier, Params p) {
        double periods = Math.max(0.0, selfElapsedDays) * p.periodsPerDay();
        return updatePeriod(self, periods, List.of(new Result(opponentRating, opponentCurrentRd, score)), multiplier, p);
    }

    /** 한 기간에 여러 결과를 반영 (Glickman 2013, step 1~8). */
    public static Rating updatePeriod(Rating self, double periods, List<Result> results, double multiplier, Params p) {
        double mu = (self.rating() - 1500.0) / SCALE;
        double phi = self.rd() / SCALE;
        double sigma = self.volatility();
        double maxPhi = p.maxRd() / SCALE;

        if (results.isEmpty()) {
            double grown = Math.min(maxPhi, Math.sqrt(phi * phi + sigma * sigma * Math.max(0.0, periods)));
            return new Rating(self.rating(), Math.max(p.minRd(), grown * SCALE), sigma);
        }

        double vInv = 0.0;
        double deltaSum = 0.0;
        for (Result r : results) {
            double muJ = (r.opponentRating() - 1500.0) / SCALE;
            double gJ = g(r.opponentRd() / SCALE);
            double eJ = e(mu, muJ, gJ);
            vInv += gJ * gJ * eJ * (1.0 - eJ);
            deltaSum += gJ * (r.score() - eJ);
        }
        if (vInv <= 0.0 || !Double.isFinite(vInv)) {
            double grown = Math.min(maxPhi, Math.sqrt(phi * phi + sigma * sigma * Math.max(0.0, periods)));
            return new Rating(self.rating(), Math.min(p.maxRd(), Math.max(p.minRd(), grown * SCALE)), sigma);
        }
        double v = 1.0 / vInv;
        double delta = v * deltaSum;

        double newSigma = newVolatility(phi, sigma, delta, v, p.tau());
        double phiStar = Math.min(maxPhi, Math.sqrt(phi * phi + Math.max(0.0, periods) * newSigma * newSigma));
        double newPhi = 1.0 / Math.sqrt(1.0 / (phiStar * phiStar) + 1.0 / v);
        double newMu = mu + multiplier * newPhi * newPhi * deltaSum;

        double newRd = Math.min(p.maxRd(), Math.max(p.minRd(), newPhi * SCALE));
        return new Rating(1500.0 + newMu * SCALE, newRd, newSigma);
    }

    static double g(double phi) {
        return 1.0 / Math.sqrt(1.0 + 3.0 * phi * phi / (Math.PI * Math.PI));
    }

    static double e(double mu, double muJ, double gJ) {
        return 1.0 / (1.0 + Math.exp(-gJ * (mu - muJ)));
    }

    /** step 5: Illinois 알고리즘으로 새 변동성 σ' 계산. */
    static double newVolatility(double phi, double sigma, double delta, double v, double tau) {
        if (tau <= 0.0 || !Double.isFinite(sigma) || sigma <= 0.0 || !Double.isFinite(v) || !Double.isFinite(delta)) {
            return sigma;
        }
        double a = Math.log(sigma * sigma);
        double phi2 = phi * phi;
        double d2 = delta * delta;

        double bigA = a;
        double bigB;
        if (d2 > phi2 + v) {
            bigB = Math.log(d2 - phi2 - v);
        } else {
            int k = 1;
            while (f(a - k * tau, a, phi2, d2, v, tau) < 0 && k < MAX_ITERATIONS) k++;
            bigB = a - k * tau;
        }

        double fA = f(bigA, a, phi2, d2, v, tau);
        double fB = f(bigB, a, phi2, d2, v, tau);
        if (!Double.isFinite(fA) || !Double.isFinite(fB)) return sigma;
        int iterations = 0;
        while (Math.abs(bigB - bigA) > CONVERGENCE && iterations++ < MAX_ITERATIONS) {
            double denomDiff = fB - fA;
            if (denomDiff == 0.0 || !Double.isFinite(denomDiff)) break;
            double bigC = bigA + (bigA - bigB) * fA / denomDiff;
            if (!Double.isFinite(bigC)) break;
            double fC = f(bigC, a, phi2, d2, v, tau);
            if (!Double.isFinite(fC)) break;
            if (fC * fB <= 0) {
                bigA = bigB;
                fA = fB;
            } else {
                fA = fA / 2.0;
            }
            bigB = bigC;
            fB = fC;
        }
        double result = Math.exp(bigA / 2.0);
        return Double.isFinite(result) && result > 0 ? result : sigma;
    }

    private static double f(double x, double a, double phi2, double d2, double v, double tau) {
        double ex = Math.exp(x);
        double denom = phi2 + v + ex;
        return ex * (d2 - phi2 - v - ex) / (2.0 * denom * denom) - (x - a) / (tau * tau);
    }
}
