package com.xyqen.missilesim;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * XYQEN Missile Sim — original educational flight-dynamics simulation.
 * Generic fictional systems, stylized physics, no real vehicle data.
 */
public class MainActivity extends Activity {
    // palette
    static final int BG = 0xFF000000, PANEL = 0xFF0A1420, PANEL2 = 0xFF0E1E30;
    static final int INK = 0xFFF5F8FC, MUT = 0xFF9FB3C8, CYAN = 0xFF00E5FF;
    static final int ORANGE = 0xFFFF8C32, GREEN = 0xFF3DFFA8, RED = 0xFFFF5470, GOLD = 0xFFFFC24B;

    SharedPreferences prefs;
    Analytics analytics;
    Typeface fReg, fSemi, fBold, fMono;
    FrameLayout root;
    LinearLayout content;
    String tab = "sim";
    long screenStart = System.currentTimeMillis();

    // ---- simulation parameters (fictional, educational) ----
    static final String[] VEHICLES = {"Dart — light & fast", "Lance — balanced", "Comet — long range", "Sparrow — trainer"};
    static final double[] V_MASS = {420, 900, 2400, 260};
    static final double[] V_DRAG = {0.055, 0.09, 0.16, 0.04};
    static final double[] V_THRUST = {95, 80, 62, 70};      // m/s^2 burn accel
    static final double[] V_BURN = {6, 9, 14, 5};           // s
    int vehicle = 1;
    double angleDeg = 42, mach = 1.6, distanceKm = 120, windMs = 6;
    int salvo = 1;
    double defDelay = 6, defMach = 2.2;
    boolean defenseOn = true;
    String weather = "Clear";
    String missionName = "Sandbox";

    // ---- live sim state ----
    final List<Physics.Body> missiles = new ArrayList<>();
    final List<Physics.Body> interceptors = new ArrayList<>();
    final List<List<float[]>> trails = new ArrayList<>();
    final List<float[]> history = new ArrayList<>(); // t, alt km, speed m/s
    boolean running = false, paused = false, finished = false;
    double simTime = 0, timeScale = 8.0, apogee = 0, maxSpeed = 0;
    double outcomeScore = 0;
    String outcome = "Set parameters, then LAUNCH.";
    boolean interceptorLaunched = false;
    int interceptsThisRun = 0, impactsThisRun = 0;
    final Random rng = new Random(1234);
    SimView simView;
    TextView readout, outcomeView;
    final Handler handler = new Handler(Looper.getMainLooper());
    long lastFrameMs = 0;
    final Runnable frame = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            double dtReal = Math.min(0.05, (now - lastFrameMs) / 1000.0);
            lastFrameMs = now;
            if (running && !paused) stepSim(dtReal * timeScale);
            if (simView != null) simView.invalidate();
            handler.postDelayed(this, 16); // ~60 fps
        }
    };

    // audio
    SoundPool pool; int sLaunch, sIntercept, sBoom, sSuccess, sClick;
    MediaPlayer ambient;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("missilesim", MODE_PRIVATE);
        analytics = new Analytics(this, prefs);
        fReg = font("fonts/inter_regular.ttf"); fSemi = font("fonts/inter_semibold.ttf");
        fBold = font("fonts/space_grotesk_bold.ttf"); fMono = font("fonts/jetbrains_mono.ttf");
        initAudio();
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        setContentView(root);
        showTab("sim");
        handler.post(frame);
    }

    @Override protected void onPause() {
        super.onPause();
        analytics.pageLeave(tab, System.currentTimeMillis() - screenStart);
        analytics.flush();
        if (ambient != null && ambient.isPlaying()) ambient.pause();
    }
    @Override protected void onResume() {
        super.onResume(); screenStart = System.currentTimeMillis();
        if (ambient != null && prefs.getBoolean("sound_on", true)) ambient.start();
    }
    @Override protected void onDestroy() {
        handler.removeCallbacks(frame);
        if (ambient != null) ambient.release();
        if (pool != null) pool.release();
        super.onDestroy();
    }

    Typeface font(String path) {
        try { return Typeface.createFromAsset(getAssets(), path); }
        catch (Exception e) { return Typeface.DEFAULT; }
    }
    Bitmap art(String name) {
        try (InputStream in = getAssets().open("art/" + name)) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) { return null; }
    }
    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    void initAudio() {
        try {
            AudioAttributes aa = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            pool = new SoundPool.Builder().setMaxStreams(6).setAudioAttributes(aa).build();
            sLaunch = loadSfx("audio/launch.wav"); sIntercept = loadSfx("audio/intercept.wav");
            sBoom = loadSfx("audio/boom.wav"); sSuccess = loadSfx("audio/success.wav");
            sClick = loadSfx("audio/click.wav");
            android.content.res.AssetFileDescriptor fd = getAssets().openFd("audio/ambient.wav");
            ambient = new MediaPlayer();
            ambient.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            ambient.setLooping(true); ambient.setVolume(0.35f, 0.35f); ambient.prepare();
            if (prefs.getBoolean("sound_on", true)) ambient.start();
        } catch (Exception ignored) { }
    }
    int loadSfx(String path) {
        try { return pool.load(getAssets().openFd(path), 1); } catch (Exception e) { return 0; }
    }
    void sfx(int id) {
        if (pool != null && id != 0 && prefs.getBoolean("sound_on", true)) pool.play(id, 1, 1, 1, 0, 1);
    }
    void buzz(long ms) {
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) { }
    }

    // ---------- UI helpers ----------
    TextView tv(String s, float size, int color, Typeface f) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setTypeface(f);
        t.setLineSpacing(0, 1.15f);
        return t;
    }
    LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    LinearLayout card() {
        LinearLayout l = col();
        l.setBackgroundColor(PANEL);
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(14), dp(7), dp(14), dp(7));
        l.setLayoutParams(lp);
        return l;
    }
    Button btn(String s, int bg, int fg) {
        Button b = new Button(this);
        b.setText(s); b.setTextSize(14); b.setTypeface(fSemi);
        b.setTextColor(fg); b.setBackgroundColor(bg);
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(46));
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(lp);
        b.setPadding(dp(16), 0, dp(16), 0);
        return b;
    }
    /** Slider row: label + value, range min..max, step granularity via int progress. */
    LinearLayout slider(String label, double min, double max, double val, String unit,
                        java.util.function.DoubleConsumer onChange) {
        LinearLayout wrap = col();
        LinearLayout head = row();
        TextView lab = tv(label, 13, MUT, fSemi);
        lab.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView valTv = tv(fmt(val) + unit, 13, CYAN, fMono);
        head.addView(lab); head.addView(valTv);
        SeekBar sb = new SeekBar(this);
        sb.setMax(1000);
        sb.setProgress((int) Math.round((val - min) / (max - min) * 1000));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                double v = min + (max - min) * p / 1000.0;
                valTv.setText(fmt(v) + unit);
                onChange.accept(v);
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { sfx(sClick); }
        });
        wrap.addView(head); wrap.addView(sb);
        return wrap;
    }
    static String fmt(double v) {
        if (Math.abs(v) >= 100) return String.format(Locale.US, "%.0f", v);
        if (Math.abs(v) >= 10) return String.format(Locale.US, "%.1f", v);
        return String.format(Locale.US, "%.2f", v);
    }

    void showTab(String t) {
        analytics.pageLeave(tab, System.currentTimeMillis() - screenStart);
        tab = t; screenStart = System.currentTimeMillis();
        analytics.screen(t, "XYQEN Missile Sim");
        root.removeAllViews();
        LinearLayout shell = col();
        shell.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // header
        LinearLayout head = row();
        head.setPadding(dp(16), dp(14), dp(16), dp(6));
        TextView title = tv("XYQEN MISSILE SIM", 19, INK, fBold);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(title);
        head.addView(tv("EDUCATIONAL SIM", 10, GOLD, fSemi));
        shell.addView(head);
        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        content = col();
        sv.addView(content);
        shell.addView(sv);
        // bottom nav
        LinearLayout nav = row();
        nav.setBackgroundColor(0xFF050B14);
        nav.setPadding(dp(6), dp(6), dp(6), dp(10));
        String[][] tabs = {{"sim", "Sim"}, {"lab", "Lab"}, {"missions", "Missions"},
                {"editor", "Editor"}, {"stats", "Stats"}};
        for (String[] tb : tabs) {
            Button b = btn(tb[1], tb[0].equals(tab) ? CYAN : PANEL2,
                    tb[0].equals(tab) ? Color.BLACK : INK);
            b.setLayoutParams(new LinearLayout.LayoutParams(0, dp(46), 1));
            b.setOnClickListener(v -> { sfx(sClick); showTab(tb[0]); });
            nav.addView(b);
        }
        shell.addView(nav);
        root.addView(shell);
        switch (tab) {
            case "lab": buildLab(); break;
            case "missions": buildMissions(); break;
            case "editor": buildEditor(); break;
            case "stats": buildStats(); break;
            default: buildSim();
        }
        content.setAlpha(0f); content.animate().alpha(1f).setDuration(260).start();
    }

    // ---------- SIM screen ----------
    void buildSim() {
        simView = new SimView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(340));
        lp.setMargins(dp(10), dp(6), dp(10), dp(4));
        simView.setLayoutParams(lp);
        content.addView(simView);

        LinearLayout c0 = card();
        readout = tv(readoutText(), 13, INK, fMono);
        c0.addView(readout);
        outcomeView = tv(outcome, 14, GOLD, fSemi);
        outcomeView.setPadding(0, dp(6), 0, 0);
        c0.addView(outcomeView);
        LinearLayout controls = row();
        Button launch = btn("▶ LAUNCH", ORANGE, Color.BLACK);
        launch.setOnClickListener(v -> launch());
        Button pause = btn(paused ? "Resume" : "Pause", PANEL2, INK);
        pause.setOnClickListener(v -> { paused = !paused; pause.setText(paused ? "Resume" : "Pause"); });
        Button slow = btn("Slow-mo", PANEL2, INK);
        slow.setOnClickListener(v -> { timeScale = timeScale <= 1 ? 8 : 0.6; slow.setText(timeScale <= 1 ? "Normal" : "Slow-mo"); });
        Button replay = btn("Replay", PANEL2, INK);
        replay.setOnClickListener(v -> launch());
        controls.addView(launch); controls.addView(pause); controls.addView(slow); controls.addView(replay);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.addView(controls); c0.addView(hs);
        content.addView(c0);

        LinearLayout c1 = card();
        c1.addView(tv("VEHICLE (FICTIONAL)", 11, MUT, fSemi));
        LinearLayout vrow = row();
        for (int i = 0; i < VEHICLES.length; i++) {
            final int idx = i;
            Button b = btn(VEHICLES[i].split(" —")[0], i == vehicle ? CYAN : PANEL2,
                    i == vehicle ? Color.BLACK : INK);
            b.setOnClickListener(v -> { vehicle = idx; buildSimRefresh(); });
            vrow.addView(b);
        }
        HorizontalScrollView hv = new HorizontalScrollView(this); hv.addView(vrow); c1.addView(hv);
        c1.addView(tv(VEHICLES[vehicle] + " · mass " + (int) V_MASS[vehicle] + " kg · burn "
                + (int) V_BURN[vehicle] + " s", 12, MUT, fReg));
        c1.addView(slider("Launch angle", 15, 75, angleDeg, "°", v -> angleDeg = v));
        c1.addView(slider("Initial speed", 0.5, 3.2, mach, " Mach", v -> mach = v));
        c1.addView(slider("Target distance", 20, 320, distanceKm, " km", v -> distanceKm = v));
        c1.addView(slider("Salvo size", 1, 8, salvo, "", v -> salvo = (int) Math.round(v)));
        content.addView(c1);

        LinearLayout c2 = card();
        c2.addView(tv("ENVIRONMENT & DEFENSE", 11, MUT, fSemi));
        LinearLayout wrow = row();
        for (String w : new String[]{"Clear", "Headwind", "Storm", "Tailwind"}) {
            Button b = btn(w, w.equals(weather) ? CYAN : PANEL2, w.equals(weather) ? Color.BLACK : INK);
            b.setOnClickListener(v -> {
                weather = w;
                windMs = w.equals("Headwind") ? -22 : w.equals("Storm") ? -12 : w.equals("Tailwind") ? 18 : 6;
                buildSimRefresh();
            });
            wrow.addView(b);
        }
        HorizontalScrollView hw = new HorizontalScrollView(this); hw.addView(wrow); c2.addView(hw);
        c2.addView(slider("Wind (east +)", -35, 35, windMs, " m/s", v -> windMs = v));
        LinearLayout drow = row();
        TextView dl = tv("Defense interceptor", 13, MUT, fSemi);
        dl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch dsw = new Switch(this); dsw.setChecked(defenseOn);
        dsw.setOnCheckedChangeListener((v, on) -> defenseOn = on);
        drow.addView(dl); drow.addView(dsw); c2.addView(drow);
        c2.addView(slider("Interceptor delay", 0, 25, defDelay, " s", v -> defDelay = v));
        c2.addView(slider("Interceptor speed", 0.8, 4.0, defMach, " Mach", v -> defMach = v));
        content.addView(c2);

        LinearLayout c3 = card();
        c3.addView(tv("FLIGHT CHART — ALTITUDE / SPEED", 11, MUT, fSemi));
        ChartView chart = new ChartView(this);
        chart.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150)));
        c3.addView(chart);
        c3.addView(tv("Mission: " + missionName + " · Physics: RK4 point-mass, quadratic drag, "
                + "density lapse, proportional-navigation interceptor. Stylized educational model.",
                12, MUT, fReg));
        content.addView(c3);
    }
    void buildSimRefresh() { showTab("sim"); }

    String readoutText() {
        Physics.Body m = missiles.isEmpty() ? null : missiles.get(0);
        double alt = m == null ? 0 : m.y / 1000.0;
        double spd = m == null ? 0 : m.speed();
        double machNow = m == null ? 0 : spd / Physics.speedOfSound(m.y);
        return String.format(Locale.US,
                "T+%.1fs   ALT %.2f km   SPD %.0f m/s (M%.2f)\nAPOGEE %.2f km   RANGE %.1f / %.0f km   WIND %+.0f m/s",
                simTime, alt, spd, machNow, apogee / 1000.0,
                m == null ? 0 : m.x / 1000.0, distanceKm, windMs);
    }

    void launch() {
        missiles.clear(); interceptors.clear(); trails.clear(); history.clear();
        simTime = 0; apogee = 0; maxSpeed = 0; finished = false;
        interceptorLaunched = false; interceptsThisRun = 0; impactsThisRun = 0;
        rng.setSeed(1234 + prefs.getInt("launches", 0));
        double v0 = mach * 343.0;
        double a = Math.toRadians(angleDeg);
        for (int i = 0; i < salvo; i++) {
            double ai = a + Math.toRadians((i - (salvo - 1) / 2.0) * 0.7);
            double vi = v0 * (1 + (i % 3 - 1) * 0.012);
            missiles.add(new Physics.Body(-i * 260.0, 60, vi * Math.cos(ai), vi * Math.sin(ai),
                    V_MASS[vehicle], V_DRAG[vehicle]));
            trails.add(new ArrayList<>());
        }
        running = true; paused = false;
        outcome = "Launched " + salvo + " × " + VEHICLES[vehicle].split(" —")[0]
                + (defenseOn ? " — defense tracking…" : " — no defense.");
        prefs.edit().putInt("launches", prefs.getInt("launches", 0) + 1).apply();
        analytics.event("sim", "launch", VEHICLES[vehicle].split(" —")[0]);
        sfx(sLaunch); buzz(60);
        if (outcomeView != null) outcomeView.setText(outcome);
    }

    double terrainM(double x) {
        return 140 + 110 * Math.sin(x / 14000.0) + 60 * Math.sin(x / 5200.0 + 1.7);
    }

    void stepSim(double dtSim) {
        int sub = Math.max(1, (int) Math.ceil(dtSim / 0.05));
        double dt = dtSim / sub;
        for (int s = 0; s < sub; s++) {
            simTime += dt;
            double gust = weather.equals("Storm") ? Math.sin(simTime * 0.9) * 9 : 0;
            double wind = windMs + gust;
            for (int i = 0; i < missiles.size(); i++) {
                Physics.Body m = missiles.get(i);
                if (!m.alive) continue;
                double ax = 0, ay = 0;
                if (simTime < V_BURN[vehicle]) {
                    double h = m.headingRad();
                    ax = V_THRUST[vehicle] * Math.cos(h);
                    ay = V_THRUST[vehicle] * Math.sin(h);
                }
                Physics.rk4(m, dt, ax, ay, wind);
                apogee = Math.max(apogee, m.y);
                maxSpeed = Math.max(maxSpeed, m.speed());
                if (trails.get(i).size() == 0 || simTime * 10 % 1 < dt * 10)
                    trails.get(i).add(new float[]{(float) m.x, (float) m.y});
                if (m.y <= terrainM(m.x)) {
                    m.alive = false; impactsThisRun++;
                    double missKm = Math.abs(m.x / 1000.0 - distanceKm);
                    if (missKm < 2.5) {
                        outcome = "IMPACT on target zone (" + fmt(missKm) + " km off). Score +" + scoreFor(missKm);
                        prefs.edit().putInt("target_hits", prefs.getInt("target_hits", 0) + 1).apply();
                        sfx(sBoom);
                    } else {
                        outcome = "Impact " + fmt(missKm) + " km from target.";
                        sfx(sBoom);
                    }
                    buzz(90);
                }
            }
            // defense launch
            if (defenseOn && !interceptorLaunched && simTime >= defDelay
                    && missiles.stream().anyMatch(m -> m.alive)) {
                interceptorLaunched = true;
                double v = defMach * 343.0;
                Physics.Body tgt = missiles.get(0);
                double ang = Math.atan2(Math.max(2000, tgt.y), tgt.x - distanceKm * 1000);
                interceptors.add(new Physics.Body(distanceKm * 1000, 80,
                        v * Math.cos(ang), v * Math.sin(ang), 380, 0.05));
                trails.add(new ArrayList<>());
                sfx(sIntercept);
            }
            for (Physics.Body ic : interceptors) {
                if (!ic.alive) continue;
                Physics.Body tgt = null; double best = 1e18;
                for (Physics.Body m : missiles) if (m.alive) {
                    double d = Math.hypot(m.x - ic.x, m.y - ic.y);
                    if (d < best) { best = d; tgt = m; }
                }
                double ax = 0, ay = 0;
                if (tgt != null) {
                    double[] g = Physics.proportionalNavigation(ic, tgt, 4.0, 260);
                    ax = g[0]; ay = g[1];
                    if (simTime < defDelay + 5) { // boost phase along heading
                        double h = ic.headingRad();
                        ax += 120 * Math.cos(h); ay += 120 * Math.sin(h);
                    }
                }
                Physics.rk4(ic, dt, ax, ay, wind);
                if (tgt != null && best < 420) {
                    double p = Physics.interceptProbability(best, 300);
                    if (rng.nextDouble() < p) {
                        tgt.alive = false; ic.alive = false; interceptsThisRun++;
                        outcome = "INTERCEPTED at " + fmt(ic.y / 1000) + " km altitude (miss "
                                + (int) best + " m). Defense wins this one.";
                        prefs.edit().putInt("intercepts", prefs.getInt("intercepts", 0) + 1).apply();
                        sfx(sBoom); buzz(120);
                    } else if (best < 120) {
                        ic.alive = false;
                        outcome = "Interceptor missed by " + (int) best + " m — proximity model said no.";
                    }
                }
                if (ic.y <= terrainM(ic.x) || simTime > defDelay + 240) ic.alive = false;
            }
            if ((int) (simTime * 2) != (int) ((simTime - dt) * 2) && !missiles.isEmpty()) {
                Physics.Body m = missiles.get(0);
                history.add(new float[]{(float) simTime, (float) (m.y / 1000), (float) m.speed()});
            }
        }
        boolean anyAlive = missiles.stream().anyMatch(m -> m.alive)
                || interceptors.stream().anyMatch(m -> m.alive);
        if (!anyAlive && running) {
            running = false; finished = true;
            outcomeScore = Math.max(0, 1000 - Math.abs(apogee / 1000 - distanceKm * 0.28) * 4)
                    + interceptsThisRun * 250 + impactsThisRun * 100;
            if (outcomeScore > prefs.getFloat("best_score", 0))
                prefs.edit().putFloat("best_score", (float) outcomeScore).apply();
            outcome += String.format(Locale.US, "  Flight %.0fs · apogee %.1f km · max M%.2f · score %.0f",
                    simTime, apogee / 1000, maxSpeed / 343.0, outcomeScore);
            checkAchievements();
            sfx(sSuccess);
        }
        if (readout != null) readout.setText(readoutText());
        if (outcomeView != null) outcomeView.setText(outcome);
    }
    int scoreFor(double missKm) { return (int) Math.max(50, 500 - missKm * 120); }

    void checkAchievements() {
        String[][] ach = {
                {"first_launch", "First Launch"}, {"target_hits", "Target Hit"},
                {"intercepts", "First Intercept"}};
        for (String[] a : ach) {
            if (prefs.getInt(a[0].equals("first_launch") ? "launches" : a[0], 0) > 0
                    && !prefs.getBoolean("ach_" + a[0], false)) {
                prefs.edit().putBoolean("ach_" + a[0], true).apply();
                Toast.makeText(this, "🏆 Achievement: " + a[1], Toast.LENGTH_LONG).show();
            }
        }
        if (apogee > 60000 && !prefs.getBoolean("ach_strato", false)) {
            prefs.edit().putBoolean("ach_strato", true).apply();
            Toast.makeText(this, "🏆 Achievement: Stratosphere (60 km)", Toast.LENGTH_LONG).show();
        }
        if (salvo >= 5 && !prefs.getBoolean("ach_salvo", false)) {
            prefs.edit().putBoolean("ach_salvo", true).apply();
            Toast.makeText(this, "🏆 Achievement: Salvo Commander", Toast.LENGTH_LONG).show();
        }
    }

    // ---------- LAB: trim / linearization / stability / autopilot ----------
    double labSpeed = 320, labAltKm = 6, labMargin = 0.12;
    double pidKp = 1.4, pidKi = 0.25, pidKd = 0.35;
    TextView labOut;
    ChartView labChart;

    void buildLab() {
        LinearLayout intro = card();
        intro.addView(tv("FLIGHT-DYNAMICS LAB", 16, INK, fBold));
        intro.addView(tv("The analysis workflow from classic modelling assignments — trim, "
                + "linearization, stability, autopilot gain tuning — rebuilt as an interactive "
                + "educational model with generic fictional coefficients.", 13, MUT, fReg));
        content.addView(intro);

        LinearLayout c = card();
        c.addView(slider("Trim speed", 140, 700, labSpeed, " m/s", v -> { labSpeed = v; updateLab(); }));
        c.addView(slider("Altitude", 0, 20, labAltKm, " km", v -> { labAltKm = v; updateLab(); }));
        c.addView(slider("Static margin", -0.05, 0.35, labMargin, "", v -> { labMargin = v; updateLab(); }));
        labOut = tv("", 13, INK, fMono);
        c.addView(labOut);
        content.addView(c);

        LinearLayout c2 = card();
        c2.addView(tv("AUTOPILOT — PID PITCH STEP RESPONSE", 11, MUT, fSemi));
        c2.addView(slider("Kp", 0, 4, pidKp, "", v -> { pidKp = v; updateLab(); }));
        c2.addView(slider("Ki", 0, 1.5, pidKi, "", v -> { pidKi = v; updateLab(); }));
        c2.addView(slider("Kd", 0, 1.5, pidKd, "", v -> { pidKd = v; updateLab(); }));
        labChart = new ChartView(this);
        labChart.labMode = true;
        labChart.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(170)));
        c2.addView(labChart);
        c2.addView(tv("Tune gains: fast rise, low overshoot, no oscillation. "
                + "Verification baseline: vacuum range/apogee formulas checked in unit tests.",
                12, MUT, fReg));
        content.addView(c2);
        updateLab();
    }

    void updateLab() {
        if (labOut == null) return;
        double alpha = Physics.trimAlphaDeg(V_MASS[vehicle], labSpeed, labAltKm * 1000, 1.9, 3.1);
        double[] A = Physics.shortPeriodA(labSpeed, labAltKm * 1000, labMargin);
        double[] eig = Physics.eigenvalues2x2(A[0], A[1], A[2], A[3]);
        double wn = Physics.naturalFreq(eig), zeta = Physics.dampingRatio(eig);
        boolean stable = eig[0] < 0 && eig[2] < 0;
        labOut.setText(String.format(Locale.US,
                "TRIM α = %.2f°  (lift = weight at %.0f m/s, %.0f km)\n"
                        + "A = [[%.2f, %.2f], [%.2f, %.2f]]\n"
                        + "λ1,2 = %.2f ± %.2fi\n"
                        + "ωn = %.2f rad/s   ζ = %.2f\n"
                        + "STABILITY: %s",
                alpha, labSpeed, labAltKm, A[0], A[1], A[2], A[3],
                eig[0], Math.abs(eig[1]), wn, zeta,
                stable ? (zeta > 0.35 ? "STABLE — well damped ✓" : "STABLE — lightly damped") : "UNSTABLE ✗"));
        labOut.setTextColor(stable ? GREEN : RED);
        if (labChart != null) labChart.invalidate();
    }

    /** PID step response of a generic 2nd-order pitch plant (educational). */
    List<float[]> pidResponse() {
        List<float[]> pts = new ArrayList<>();
        double y = 0, dy = 0, integ = 0, dt = 0.02;
        double[] A = Physics.shortPeriodA(labSpeed, labAltKm * 1000, labMargin);
        double[] eig = Physics.eigenvalues2x2(A[0], A[1], A[2], A[3]);
        double wn = Math.max(0.6, Physics.naturalFreq(eig));
        double zeta = Math.max(0.05, Physics.dampingRatio(eig));
        for (int i = 0; i <= 400; i++) {
            double t = i * dt;
            double err = 1.0 - y;
            integ += err * dt;
            double u = pidKp * err + pidKi * integ - pidKd * dy;
            double ddy = wn * wn * (u - y) - 2 * zeta * wn * dy;
            dy += ddy * dt; y += dy * dt;
            if (i % 4 == 0) pts.add(new float[]{(float) t, (float) y, 0});
        }
        return pts;
    }

    // ---------- MISSIONS ----------
    static final Object[][] MISSIONS = {
            {"First Flight", "Trainer hop, no defense. Learn the arc.", 3, 32.0, 0.9, 45.0, 0.0, 1, false},
            {"Headwind Test", "Punch through a 22 m/s headwind.", 1, 45.0, 1.8, 120.0, -22.0, 1, false},
            {"Beat the Shield", "Defense is on. Saturation or speed?", 0, 38.0, 2.4, 150.0, 4.0, 3, true},
            {"Storm Run", "Gusting storm winds, long shot.", 2, 44.0, 2.0, 240.0, -12.0, 2, true},
            {"Salvo Day", "Five-vehicle salvo vs defense.", 1, 42.0, 1.7, 130.0, 6.0, 5, true},
            {"Stratosphere", "Apogee above 60 km.", 2, 68.0, 2.8, 200.0, 0.0, 1, false},
    };
    void buildMissions() {
        LinearLayout intro = card();
        intro.addView(tv("CAMPAIGN MISSIONS", 16, INK, fBold));
        intro.addView(tv("Preset scenarios with objectives. Tap one to load it into the Sim, then launch.",
                13, MUT, fReg));
        content.addView(intro);
        for (Object[] m : MISSIONS) {
            LinearLayout c = card();
            c.addView(tv((String) m[0], 15, INK, fBold));
            c.addView(tv((String) m[1], 13, MUT, fReg));
            c.addView(tv(String.format(Locale.US, "%s · %.0f° · M%.1f · %.0f km · salvo %d · defense %s",
                    VEHICLES[(int) m[2]].split(" —")[0], m[3], m[4], m[5], m[7],
                    (boolean) m[8] ? "ON" : "OFF"), 12, CYAN, fMono));
            Button b = btn("Load mission", CYAN, Color.BLACK);
            b.setOnClickListener(v -> {
                missionName = (String) m[0]; vehicle = (int) m[2];
                angleDeg = (double) m[3]; mach = (double) m[4]; distanceKm = (double) m[5];
                windMs = (double) m[6]; salvo = (int) m[7]; defenseOn = (boolean) m[8];
                weather = windMs < -15 ? "Headwind" : "Clear";
                analytics.event("missions", "load", missionName);
                showTab("sim");
                Toast.makeText(this, "Mission loaded: " + missionName, Toast.LENGTH_SHORT).show();
            });
            c.addView(b);
            content.addView(c);
        }
    }

    // ---------- EDITOR ----------
    void buildEditor() {
        LinearLayout c = card();
        c.addView(tv("SCENARIO EDITOR", 16, INK, fBold));
        c.addView(tv("Save the current Sim parameters as a named scenario. "
                + "Current: " + VEHICLES[vehicle].split(" —")[0] + ", " + fmt(angleDeg) + "°, M"
                + fmt(mach) + ", " + fmt(distanceKm) + " km, wind " + fmt(windMs)
                + " m/s, salvo " + salvo + ", defense " + (defenseOn ? "on" : "off") + ".",
                13, MUT, fReg));
        EditText name = new EditText(this);
        name.setHint("Scenario name");
        name.setTextColor(INK); name.setHintTextColor(MUT);
        c.addView(name);
        Button save = btn("Save scenario", CYAN, Color.BLACK);
        save.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) n = "Scenario " + (loadScenarios().length() + 1);
            try {
                JSONArray arr = loadScenarios();
                JSONObject o = new JSONObject();
                o.put("name", n); o.put("vehicle", vehicle); o.put("angle", angleDeg);
                o.put("mach", mach); o.put("dist", distanceKm); o.put("wind", windMs);
                o.put("salvo", salvo); o.put("defense", defenseOn);
                o.put("defDelay", defDelay); o.put("defMach", defMach);
                arr.put(o);
                prefs.edit().putString("scenarios", arr.toString()).apply();
                Toast.makeText(this, "Saved " + n, Toast.LENGTH_SHORT).show();
                showTab("editor");
            } catch (Exception e) { Toast.makeText(this, "Save failed", Toast.LENGTH_SHORT).show(); }
        });
        c.addView(save);
        content.addView(c);

        JSONArray arr = loadScenarios();
        if (arr.length() == 0) {
            LinearLayout e = card();
            e.addView(tv("No saved scenarios yet.", 13, MUT, fReg));
            content.addView(e);
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final int idx = i;
            LinearLayout sc = card();
            sc.addView(tv(o.optString("name"), 15, INK, fBold));
            sc.addView(tv(String.format(Locale.US, "%s · %.0f° · M%.1f · %.0f km · salvo %d",
                    VEHICLES[o.optInt("vehicle", 1)].split(" —")[0],
                    o.optDouble("angle"), o.optDouble("mach"), o.optDouble("dist"),
                    o.optInt("salvo", 1)), 12, CYAN, fMono));
            LinearLayout r = row();
            Button load = btn("Load", CYAN, Color.BLACK);
            load.setOnClickListener(v -> {
                vehicle = o.optInt("vehicle", 1); angleDeg = o.optDouble("angle", 42);
                mach = o.optDouble("mach", 1.6); distanceKm = o.optDouble("dist", 120);
                windMs = o.optDouble("wind", 0); salvo = o.optInt("salvo", 1);
                defenseOn = o.optBoolean("defense", true);
                defDelay = o.optDouble("defDelay", 6); defMach = o.optDouble("defMach", 2.2);
                missionName = o.optString("name");
                showTab("sim");
            });
            Button del = btn("Delete", PANEL2, RED);
            del.setOnClickListener(v -> {
                JSONArray a2 = loadScenarios(); a2.remove(idx);
                prefs.edit().putString("scenarios", a2.toString()).apply();
                showTab("editor");
            });
            r.addView(load); r.addView(del); sc.addView(r);
            content.addView(sc);
        }
    }
    JSONArray loadScenarios() {
        try { return new JSONArray(prefs.getString("scenarios", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }

    // ---------- STATS / SETTINGS ----------
    void buildStats() {
        LinearLayout c = card();
        c.addView(tv("STATS", 16, INK, fBold));
        int launches = prefs.getInt("launches", 0);
        int hits = prefs.getInt("target_hits", 0);
        int ints = prefs.getInt("intercepts", 0);
        c.addView(tv(String.format(Locale.US,
                "Launches: %d\nTarget-zone impacts: %d\nIntercepts scored: %d\nBest score: %.0f\nSaved scenarios: %d",
                launches, hits, ints, prefs.getFloat("best_score", 0), loadScenarios().length()),
                14, INK, fMono));
        content.addView(c);

        LinearLayout a = card();
        a.addView(tv("ACHIEVEMENTS", 11, MUT, fSemi));
        String[][] ach = {{"ach_first_launch", "First Launch"}, {"ach_target_hits", "Target Hit"},
                {"ach_intercepts", "First Intercept"}, {"ach_strato", "Stratosphere (60 km)"},
                {"ach_salvo", "Salvo Commander"}};
        for (String[] x : ach) {
            boolean got = prefs.getBoolean(x[0], false);
            a.addView(tv((got ? "🏆 " : "🔒 ") + x[1], 14, got ? GOLD : MUT, fReg));
        }
        content.addView(a);

        LinearLayout s = card();
        s.addView(tv("SETTINGS", 11, MUT, fSemi));
        LinearLayout r1 = row();
        TextView l1 = tv("Sound & ambient", 13, MUT, fSemi);
        l1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch sw1 = new Switch(this);
        sw1.setChecked(prefs.getBoolean("sound_on", true));
        sw1.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean("sound_on", on).apply();
            if (ambient != null) { if (on) ambient.start(); else ambient.pause(); }
        });
        r1.addView(l1); r1.addView(sw1); s.addView(r1);
        LinearLayout r2 = row();
        TextView l2 = tv("Share app analytics with analytics (counts only)", 13, MUT, fSemi);
        l2.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch sw2 = new Switch(this);
        sw2.setChecked(analytics.enabled());
        sw2.setOnCheckedChangeListener((v, on) -> analytics.setEnabled(on));
        r2.addView(l2); r2.addView(sw2); s.addView(r2);
        content.addView(s);

        LinearLayout about = card();
        about.addView(tv("ABOUT", 11, MUT, fSemi));
        about.addView(tv("XYQEN Missile Sim v1.0 — an original educational flight-dynamics "
                + "simulation inspired by classic modelling-and-simulation coursework "
                + "(trim, linearization, stability, autopilot design). All vehicles are "
                + "fictional, physics is stylized point-mass modelling, and there is no "
                + "real-world vehicle or targeting data. For learning and play only.", 13, MUT, fReg));
        content.addView(about);
    }

    // ---------- Views ----------
    class SimView extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Bitmap hero;
        SimView(Context ctx) {
            super(ctx);
            hero = art(weather.equals("Storm") ? "hero_storm.jpg"
                    : weather.equals("Headwind") ? "hero_twilight.jpg"
                    : weather.equals("Tailwind") ? "hero_aurora.jpg" : "hero_night.jpg");
        }
        @Override protected void onDraw(Canvas cv) {
            int W = getWidth(), H = getHeight();
            if (hero != null) {
                float sc = Math.max((float) W / hero.getWidth(), (float) H / hero.getHeight());
                float w = hero.getWidth() * sc, h = hero.getHeight() * sc;
                cv.drawBitmap(hero, null, new RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), p);
            } else cv.drawColor(0xFF04101F);
            double worldW = Math.max(distanceKm * 1000 * 1.18, 60000);
            double worldH = Math.max(apogee * 1.25, distanceKm * 1000 * 0.42);
            // grid
            p.setColor(0x22FFFFFF); p.setStrokeWidth(1);
            for (int i = 1; i < 6; i++) {
                cv.drawLine(W * i / 6f, 0, W * i / 6f, H, p);
                cv.drawLine(0, H * i / 6f, W, H * i / 6f, p);
            }
            // terrain
            Path terr = new Path(); terr.moveTo(0, H);
            for (int px = 0; px <= W; px += 8) {
                double wx = px / (double) W * worldW - worldW * 0.06;
                float py = (float) (H - terrainM(wx) / worldH * H);
                terr.lineTo(px, py);
            }
            terr.lineTo(W, H); terr.close();
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, H * 0.7f, 0, H, 0xFF12314E, 0xFF02070F, Shader.TileMode.CLAMP));
            cv.drawPath(terr, p); p.setShader(null);
            // bases
            float launchX = sx(0, W, worldW), targetX = sx(distanceKm * 1000, W, worldW);
            drawBase(cv, launchX, H, worldH, CYAN, "LAUNCH");
            drawBase(cv, targetX, H, worldH, ORANGE, "TARGET");
            // trails
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < trails.size(); i++) {
                List<float[]> tr = trails.get(i);
                if (tr.size() < 2) continue;
                boolean isInterceptor = i >= missiles.size();
                p.setColor(isInterceptor ? GREEN : CYAN);
                p.setAlpha(210); p.setStrokeWidth(3f);
                Path path = new Path();
                for (int j = 0; j < tr.size(); j++) {
                    float x = sx(tr.get(j)[0], W, worldW), y = sy(tr.get(j)[1], H, worldH);
                    if (j == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                cv.drawPath(path, p);
            }
            p.setAlpha(255);
            for (Physics.Body m : missiles) if (m.alive) drawVehicle(cv, m, W, H, worldW, worldH, ORANGE);
            for (Physics.Body m : interceptors) if (m.alive) drawVehicle(cv, m, W, H, worldW, worldH, GREEN);
            // globe inset: great-circle progress arc
            float gx = W - dp(64), gy = dp(64), gr = dp(52);
            p.setStyle(Paint.Style.FILL); p.setColor(0xCC06182E);
            cv.drawCircle(gx, gy, gr, p);
            p.setStyle(Paint.Style.STROKE); p.setColor(CYAN); p.setStrokeWidth(2);
            cv.drawCircle(gx, gy, gr, p);
            p.setColor(0x5500E5FF);
            cv.drawOval(new RectF(gx - gr * .45f, gy - gr, gx + gr * .45f, gy + gr), p);
            cv.drawLine(gx - gr, gy, gx + gr, gy, p);
            double prog = missiles.isEmpty() ? 0
                    : Math.max(0, Math.min(1, missiles.get(0).x / (distanceKm * 1000)));
            Path arc = new Path();
            for (int i = 0; i <= 40; i++) {
                double t = i / 40.0 * prog;
                float x = (float) (gx - gr * .8 + t * gr * 1.6);
                float y = (float) (gy + gr * .45 - Math.sin(t * Math.PI) * gr * .95);
                if (i == 0) arc.moveTo(x, y); else arc.lineTo(x, y);
            }
            p.setColor(GOLD); p.setStrokeWidth(3); cv.drawPath(arc, p);
            p.setStyle(Paint.Style.FILL); p.setColor(INK); p.setTextSize(dp(10)); p.setTypeface(fMono);
            cv.drawText("GLOBE", gx - dp(16), gy + gr + dp(14), p);
            if (!running && missiles.isEmpty()) {
                p.setColor(0xAAFFFFFF); p.setTextSize(dp(15)); p.setTypeface(fSemi);
                cv.drawText("Press LAUNCH", dp(18), dp(30), p);
            }
        }
        float sx(double wx, int W, double worldW) {
            return (float) ((wx / worldW + 0.06) * W);
        }
        float sy(double wy, int H, double worldH) {
            return (float) (H - wy / worldH * H);
        }
        void drawBase(Canvas cv, float x, int H, double worldH, int color, String label) {
            float gy = sy(terrainM((x / getWidth() - 0.06) * Math.max(distanceKm * 1000 * 1.18, 60000)), H, worldH);
            p.setStyle(Paint.Style.FILL); p.setColor(color);
            cv.drawRect(x - dp(3), gy - dp(22), x + dp(3), gy, p);
            cv.drawCircle(x, gy - dp(26), dp(5), p);
            p.setColor(INK); p.setTextSize(dp(9)); p.setTypeface(fMono);
            cv.drawText(label, x - dp(20), gy + dp(14), p);
        }
        void drawVehicle(Canvas cv, Physics.Body m, int W, int H, double worldW, double worldH, int color) {
            float x = sx(m.x, W, worldW), y = sy(m.y, H, worldH);
            double h = m.headingRad();
            float L = dp(17), Wd = dp(4.5f);
            Path body = new Path();
            body.moveTo(x + (float) Math.cos(h) * L, y - (float) Math.sin(h) * L);
            body.lineTo(x - (float) Math.cos(h) * L * .7f - (float) Math.sin(h) * Wd,
                    y + (float) Math.sin(h) * L * .7f - (float) Math.cos(h) * Wd);
            body.lineTo(x - (float) Math.cos(h) * L * .7f + (float) Math.sin(h) * Wd,
                    y + (float) Math.sin(h) * L * .7f + (float) Math.cos(h) * Wd);
            body.close();
            // exhaust glow
            p.setStyle(Paint.Style.FILL); p.setColor(0x66FF8C32);
            cv.drawCircle(x - (float) Math.cos(h) * L, y + (float) Math.sin(h) * L, dp(7), p);
            p.setColor(color); cv.drawPath(body, p);
            p.setColor(INK); cv.drawCircle(x, y, dp(2.2f), p);
        }
    }

    class ChartView extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean labMode = false;
        ChartView(Context ctx) { super(ctx); }
        @Override protected void onDraw(Canvas cv) {
            int W = getWidth(), H = getHeight();
            cv.drawColor(0xFF050D18);
            p.setColor(0x33FFFFFF); p.setStrokeWidth(1);
            for (int i = 1; i < 4; i++) cv.drawLine(0, H * i / 4f, W, H * i / 4f, p);
            List<float[]> pts = labMode ? pidResponse() : history;
            if (pts.size() < 2) {
                p.setColor(MUT); p.setTextSize(dp(12)); p.setTypeface(fReg);
                cv.drawText(labMode ? "Tune gains to see response" : "Launch to record flight data",
                        dp(12), H / 2f, p);
                return;
            }
            float maxT = pts.get(pts.size() - 1)[0];
            float maxA = 0.001f, maxS = 0.001f;
            for (float[] q : pts) { maxA = Math.max(maxA, q[1]); maxS = Math.max(maxS, q[2]); }
            if (labMode) { maxA = Math.max(1.3f, maxA); }
            // setpoint line for lab
            if (labMode) {
                p.setColor(0x88FFC24B); p.setStrokeWidth(2);
                float y = H - (1.0f / maxA) * (H - dp(16)) - dp(8);
                cv.drawLine(0, y, W, y, p);
            }
            drawSeries(cv, pts, 1, maxT, maxA, CYAN, W, H);
            if (!labMode) drawSeries(cv, pts, 2, maxT, maxS, ORANGE, W, H);
            p.setStyle(Paint.Style.FILL); p.setTextSize(dp(10)); p.setTypeface(fMono);
            p.setColor(CYAN);
            cv.drawText(labMode ? "pitch response" : "altitude km", dp(8), dp(14), p);
            if (!labMode) { p.setColor(ORANGE); cv.drawText("speed m/s", dp(90), dp(14), p); }
        }
        void drawSeries(Canvas cv, List<float[]> pts, int idx, float maxT, float maxV,
                        int color, int W, int H) {
            p.setStyle(Paint.Style.STROKE); p.setColor(color); p.setStrokeWidth(3);
            p.setStrokeCap(Paint.Cap.ROUND);
            Path path = new Path();
            for (int i = 0; i < pts.size(); i++) {
                float x = maxT == 0 ? 0 : pts.get(i)[0] / maxT * (W - dp(16)) + dp(8);
                float y = H - (pts.get(i)[idx] / maxV) * (H - dp(24)) - dp(8);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            cv.drawPath(path, p);
        }
    }
}
