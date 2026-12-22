import com.xyqen.missilesim.Physics;

public class PhysicsTest {
    static int pass = 0, fail = 0;
    static void check(String name, boolean ok) {
        if (ok) { pass++; } else { fail++; System.out.println("FAIL: " + name); }
    }
    static boolean near(double a, double b, double tol) { return Math.abs(a - b) <= tol; }

    public static void main(String[] args) {
        // vacuum projectile verification
        check("vacuum range 45deg", near(Physics.vacuumRange(100, Math.PI/4), 10000/9.80665, 1));
        check("vacuum apogee", near(Physics.vacuumApogee(100, Math.PI/2), 10000/(2*9.80665), 1));
        check("vacuum time", near(Physics.vacuumFlightTime(100, Math.PI/2), 200/9.80665, .01));
        check("range symmetric", near(Physics.vacuumRange(300, Math.toRadians(30)),
                Physics.vacuumRange(300, Math.toRadians(60)), .001));

        // RK4 no-drag matches vacuum
        Physics.Body b = new Physics.Body(0, 0, 100*Math.cos(Math.PI/4), 100*Math.sin(Math.PI/4), 100, 0);
        double t = 0, apogee = 0;
        while (b.y >= 0 && t < 60) { Physics.rk4(b, 0.01, 0, 0, 0); t += 0.01; apogee = Math.max(apogee, b.y); }
        check("rk4 range ~ vacuum", near(b.x, Physics.vacuumRange(100, Math.PI/4), 8));
        check("rk4 apogee ~ vacuum", near(apogee, Physics.vacuumApogee(100, Math.PI/4), 3));

        // drag reduces range
        Physics.Body d = new Physics.Body(0, 0, 500, 500, 900, 0.09);
        Physics.Body n = new Physics.Body(0, 0, 500, 500, 900, 0);
        for (int i = 0; i < 4000; i++) { Physics.rk4(d, .05, 0, 0, 0); Physics.rk4(n, .05, 0, 0, 0); }
        check("drag slows", d.speed() < n.speed());
        check("density lapses", Physics.airDensity(10000) < Physics.airDensity(0) * 0.4);
        check("sound speed sea level", near(Physics.speedOfSound(0), 340, 3));

        // proportional navigation: interceptor closes on crossing target
        Physics.Body chaser = new Physics.Body(0, 5000, 600, 0, 380, 0.0);
        Physics.Body target = new Physics.Body(20000, 9000, -300, -40, 900, 0.0);
        double minDist = 1e18;
        for (int i = 0; i < 2000; i++) {
            double[] g = Physics.proportionalNavigation(chaser, target, 4.0, 400);
            Physics.rk4(chaser, .05, g[0], g[1] + Physics.G, 0); // cancel gravity for guidance test
            Physics.rk4(target, .05, 0, Physics.G, 0);
            minDist = Math.min(minDist, Math.hypot(target.x-chaser.x, target.y-chaser.y));
            if (minDist < 200) break;
        }
        check("PN intercept closes <200m (got " + (int) minDist + ")", minDist < 200);

        // intercept probability monotonic
        check("Pk at 0 = 1", Physics.interceptProbability(0, 300) == 1.0);
        check("Pk decays", Physics.interceptProbability(600, 300) < Physics.interceptProbability(150, 300));

        // trim: faster -> smaller alpha
        double a1 = Physics.trimAlphaDeg(900, 200, 5000, 1.9, 3.1);
        double a2 = Physics.trimAlphaDeg(900, 500, 5000, 1.9, 3.1);
        check("trim alpha positive", a1 > 0);
        check("trim alpha falls with speed", a2 < a1);

        // eigenvalues / stability
        double[] A = Physics.shortPeriodA(320, 6000, 0.12);
        double[] eig = Physics.eigenvalues2x2(A[0], A[1], A[2], A[3]);
        check("stable margin -> negative real parts", eig[0] < 0 && eig[2] < 0);
        check("wn positive", Physics.naturalFreq(eig) > 0);
        check("zeta in (0,1.5)", Physics.dampingRatio(eig) > 0 && Physics.dampingRatio(eig) < 1.5);
        double[] A2 = Physics.shortPeriodA(320, 6000, -0.45);
        double[] eig2 = Physics.eigenvalues2x2(A2[0], A2[1], A2[2], A2[3]);
        check("negative margin less stable", eig2[0] > eig[0]);

        // great circle
        check("GC NYC-LA ~3974km", near(Physics.greatCircleKm(40.71,-74.0,34.05,-118.24), 3974, 60));
        check("GC zero", Physics.greatCircleKm(10, 10, 10, 10) < 0.01);

        System.out.println("PhysicsTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
