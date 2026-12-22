package com.xyqen.missilesim;

/**
 * Original educational point-mass flight physics for XYQEN Missile Sim.
 * Generic fictional systems only. No real vehicle data.
 * SI units internally: metres, seconds, m/s, radians unless noted.
 */
public final class Physics {
    public static final double G = 9.80665;
    public static final double RHO0 = 1.225;
    public static final double SCALE_HEIGHT = 8500.0;

    private Physics() {}

    public static double airDensity(double altitudeM) {
        return RHO0 * Math.exp(-Math.max(0, altitudeM) / SCALE_HEIGHT);
    }

    public static double speedOfSound(double altitudeM) {
        double t = Math.max(180.0, 288.15 - 0.0065 * Math.min(altitudeM, 11000));
        return Math.sqrt(1.4 * 287.05 * t);
    }

    /** Mutable 2-D state: x east, y up. */
    public static final class Body {
        public double x, y, vx, vy;
        public double massKg, dragArea; // Cd*A (m^2), generic fictional value
        public boolean alive = true;
        public Body(double x, double y, double vx, double vy, double massKg, double dragArea) {
            this.x = x; this.y = y; this.vx = vx; this.vy = vy;
            this.massKg = massKg; this.dragArea = dragArea;
        }
        public double speed() { return Math.hypot(vx, vy); }
        public double headingRad() { return Math.atan2(vy, vx); }
    }

    private static double[] deriv(Body b, double ax, double ay, double windX) {
        double rvx = b.vx - windX, rvy = b.vy;
        double rs = Math.hypot(rvx, rvy);
        double drag = 0.5 * airDensity(b.y) * rs * b.dragArea / Math.max(1, b.massKg);
        return new double[]{b.vx, b.vy, ax - drag * rvx, ay - G - drag * rvy};
    }

    /** One RK4 step with an applied (thrust/guidance) acceleration. */
    public static void rk4(Body b, double dt, double ax, double ay, double windX) {
        double[] s0 = {b.x, b.y, b.vx, b.vy};
        double[] k1 = deriv(b, ax, ay, windX);
        Body t = new Body(s0[0] + k1[0]*dt/2, s0[1] + k1[1]*dt/2,
                s0[2] + k1[2]*dt/2, s0[3] + k1[3]*dt/2, b.massKg, b.dragArea);
        double[] k2 = deriv(t, ax, ay, windX);
        t = new Body(s0[0] + k2[0]*dt/2, s0[1] + k2[1]*dt/2,
                s0[2] + k2[2]*dt/2, s0[3] + k2[3]*dt/2, b.massKg, b.dragArea);
        double[] k3 = deriv(t, ax, ay, windX);
        t = new Body(s0[0] + k3[0]*dt, s0[1] + k3[1]*dt,
                s0[2] + k3[2]*dt, s0[3] + k3[3]*dt, b.massKg, b.dragArea);
        double[] k4 = deriv(t, ax, ay, windX);
        b.x  = s0[0] + dt/6 * (k1[0] + 2*k2[0] + 2*k3[0] + k4[0]);
        b.y  = s0[1] + dt/6 * (k1[1] + 2*k2[1] + 2*k3[1] + k4[1]);
        b.vx = s0[2] + dt/6 * (k1[2] + 2*k2[2] + 2*k3[2] + k4[2]);
        b.vy = s0[3] + dt/6 * (k1[3] + 2*k2[3] + 2*k3[3] + k4[3]);
    }

    /** Vacuum projectile range (verification baseline). */
    public static double vacuumRange(double v, double angleRad) {
        return v * v * Math.sin(2 * angleRad) / G;
    }
    public static double vacuumApogee(double v, double angleRad) {
        double vy = v * Math.sin(angleRad);
        return vy * vy / (2 * G);
    }
    public static double vacuumFlightTime(double v, double angleRad) {
        return 2 * v * Math.sin(angleRad) / G;
    }

    /**
     * Proportional-navigation guidance acceleration for an interceptor.
     * Returns {ax, ay} capped at maxAccel. Educational generic law.
     */
    public static double[] proportionalNavigation(Body chaser, Body target,
                                                  double navConstant, double maxAccel) {
        double rx = target.x - chaser.x, ry = target.y - chaser.y;
        double range = Math.max(1.0, Math.hypot(rx, ry));
        double rvx = target.vx - chaser.vx, rvy = target.vy - chaser.vy;
        double closing = -(rx * rvx + ry * rvy) / range;
        double losRate = (rx * rvy - ry * rvx) / (range * range);
        // acceleration perpendicular to chaser velocity
        double sp = Math.max(1.0, chaser.speed());
        double px = -chaser.vy / sp, py = chaser.vx / sp;
        double a = navConstant * Math.max(0, closing) * losRate;
        a = Math.max(-maxAccel, Math.min(maxAccel, a));
        return new double[]{a * px, a * py};
    }

    /** Probability of intercept given miss distance (proximity model). */
    public static double interceptProbability(double missM, double lethalRadiusM) {
        if (missM <= 0) return 1.0;
        double z = missM / Math.max(1.0, lethalRadiusM);
        return Math.exp(-z * z);
    }

    // ---------- Trim / linearization / stability (educational) ----------

    /**
     * Trim angle of attack (deg) for level flight: lift = weight.
     * CL = clAlpha * alpha. Generic fictional coefficients.
     */
    public static double trimAlphaDeg(double massKg, double speedMs, double altitudeM,
                                      double wingAreaM2, double clAlphaPerRad) {
        double q = 0.5 * airDensity(altitudeM) * speedMs * speedMs;
        double clNeeded = massKg * G / Math.max(1.0, q * wingAreaM2);
        return Math.toDegrees(clNeeded / clAlphaPerRad);
    }

    /** Eigenvalues of a 2x2 matrix, returned {re1, im1, re2, im2}. */
    public static double[] eigenvalues2x2(double a, double b, double c, double d) {
        double tr = a + d, det = a * d - b * c;
        double disc = tr * tr / 4 - det;
        if (disc >= 0) {
            double s = Math.sqrt(disc);
            return new double[]{tr/2 + s, 0, tr/2 - s, 0};
        }
        double s = Math.sqrt(-disc);
        return new double[]{tr/2, s, tr/2, -s};
    }

    /**
     * Short-period style 2-state linearization (alpha, q) with generic
     * fictional derivatives scaled by dynamic pressure. Returns A matrix
     * {a11,a12,a21,a22}. Stability improves with static margin.
     */
    public static double[] shortPeriodA(double speedMs, double altitudeM, double staticMargin) {
        double qbar = 0.5 * airDensity(altitudeM) * speedMs * speedMs;
        double scale = Math.min(2.2, Math.max(0.25, qbar / 30000.0));
        double za = -1.15 * scale;                 // lift slope effect
        double ma = -14.0 * scale * (0.35 + staticMargin); // pitch stiffness
        double mq = -0.85 * scale;                 // pitch damping
        return new double[]{za, 1.0, ma, mq};
    }

    public static double naturalFreq(double[] eig) {
        return Math.hypot(eig[0], eig[1]);
    }
    public static double dampingRatio(double[] eig) {
        double wn = naturalFreq(eig);
        return wn == 0 ? 0 : -eig[0] / wn;
    }

    /** Great-circle distance km between lat/lon points. */
    public static double greatCircleKm(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = Math.toRadians(lat2 - lat1), dl = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dp/2)*Math.sin(dp/2)
                + Math.cos(p1)*Math.cos(p2)*Math.sin(dl/2)*Math.sin(dl/2);
        return 12742.0 * Math.asin(Math.min(1, Math.sqrt(h)));
    }
}
