package ru.vasya.zhuk;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.TextView;
import java.util.Random;

public class BugService extends Service {
    private static final String[] PHRASES = {"Вась, привет!", "Ползу по делам…", "Нажми на меня!",
            "Я не баг, я фича", "Чем помочь?", "Щекотно!", "А крошек нет?",
            "Вась!", "лалка", "Клод!", "Вайбкод!", "Победа!", "газява", "кирики", "хрумки"};
    private final Random r = new Random();
    private WindowManager wm;
    private View bug;
    private TextView say;
    private WindowManager.LayoutParams bp, sp;
    private float x = 100, y = 300, tx = 300, ty = 600, d;
    private long lastFrame;
    private float sinceSay, heading, speed, walk;
    private boolean held, dragged;
    private float downX, downY, startX, startY;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationChannel ch = new NotificationChannel("bug", "Жучок", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        startForeground(1, new Notification.Builder(this, "bug")
                .setSmallIcon(android.R.drawable.star_on)
                .setContentTitle("Жучок ползает").build());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        d = getResources().getDisplayMetrics().density;
        bug = new BugView(this);
        // короткое нажатие открывает Claude, движение пальцем таскает жука
        bug.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    held = true;
                    dragged = false;
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = x;
                    startY = y;
                    break;
                case MotionEvent.ACTION_MOVE:
                    float mx = e.getRawX() - downX, my = e.getRawY() - downY;
                    if (Math.hypot(mx, my) > ViewConfiguration.get(this).getScaledTouchSlop()) dragged = true;
                    if (dragged) {
                        x = startX + mx;
                        y = startY + my;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    held = false;
                    if (dragged) {
                        tx = x;
                        ty = y;
                    } else if (e.getActionMasked() == MotionEvent.ACTION_UP) openClaude();
                    break;
            }
            return true;
        });
        say = new TextView(this);
        say.setText(PHRASES[0]);
        say.setTextColor(Color.BLACK);
        say.setBackgroundColor(Color.WHITE);
        say.setPadding((int) (8 * d), (int) (4 * d), (int) (8 * d), (int) (4 * d));
        bp = params((int) (64 * d), (int) (64 * d), 0);
        // фраза пропускает касания; alpha 0.8 нужна для этого на Android 12+
        sp = params(-2, -2, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        sp.alpha = 0.8f;
        wm.addView(bug, bp);
        wm.addView(say, sp);
        Choreographer.getInstance().postFrameCallback(step);
    }

    private WindowManager.LayoutParams params(int w, int ht, int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, ht,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | flags, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        return p;
    }

    private final Choreographer.FrameCallback step = new Choreographer.FrameCallback() {
        @Override public void doFrame(long now) {
            float dt = lastFrame == 0 ? 0 : Math.min(0.05f, (now - lastFrame) / 1e9f);
            lastFrame = now;
            int sw = getResources().getDisplayMetrics().widthPixels;
            int sh = getResources().getDisplayMetrics().heightPixels;
            float dx = tx - x, dy = ty - y, len = (float) Math.hypot(dx, dy);
            float want = 0;
            if (!held) {
                if (len < 24 * d) {
                    tx = r.nextInt(Math.max(1, sw - bp.width));
                    ty = r.nextInt(Math.max(1, sh - 2 * bp.height));
                } else {
                    want = 70 * d;
                    float turn = (float) Math.atan2(dy, dx) - heading;
                    turn = (float) Math.atan2(Math.sin(turn), Math.cos(turn));
                    heading += turn * Math.min(1, 5 * dt);
                }
            }
            // плавный разгон и торможение
            speed = held ? 0 : speed + (want - speed) * Math.min(1, 4 * dt);
            if (!held) {
                x += Math.cos(heading) * speed * dt;
                y += Math.sin(heading) * speed * dt;
            }
            walk += dt * (held ? 22 : 4 + speed / d * 0.2f);
            ((BugView) bug).walk = walk;
            bug.setRotation((float) Math.toDegrees(heading) + 90);
            sinceSay += dt;
            if (sinceSay >= 3) {
                sinceSay = 0;
                say.setText(PHRASES[r.nextInt(PHRASES.length)]);
            }
            bp.x = (int) x;
            bp.y = (int) y;
            sp.x = Math.max(0, Math.min(sw - say.getWidth(), bp.x));
            sp.y = Math.max(0, bp.y - (int) (34 * d));
            wm.updateViewLayout(bug, bp);
            wm.updateViewLayout(say, sp);
            bug.invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void openClaude() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.anthropic.claude");
        if (i == null) i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new"));
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override public void onDestroy() {
        Choreographer.getInstance().removeFrameCallback(step);
        wm.removeView(bug);
        wm.removeView(say);
        super.onDestroy();
    }

    // Поворот рисуем внутри холста: окно оверлея само не вращается
    static class BugView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float angle;
        float walk;
        BugView(Context c) { super(c); }
        @Override public void setRotation(float a) { angle = a; }
        @Override protected void onDraw(Canvas c) {
            c.scale(getWidth() / 100f, getHeight() / 100f);
            c.rotate(angle, 50, 50);
            p.setColor(Color.BLACK);
            p.setStrokeWidth(5);
            float s = 6 * (float) Math.sin(walk);
            for (int k = 0; k < 3; k++) {
                float ly = 35 + k * 18, off = k % 2 == 0 ? s : -s;
                c.drawLine(50, ly, 14, ly + off, p);
                c.drawLine(50, ly, 86, ly - off, p);
            }
            c.drawCircle(50, 24, 14, p);
            p.setColor(Color.rgb(255, 140, 0));
            c.drawOval(25, 28, 75, 90, p);
            p.setColor(Color.BLACK);
            c.drawLine(50, 28, 50, 90, p);
            for (int k = 0; k < 4; k++) c.drawCircle(k % 2 == 0 ? 38 : 62, k < 2 ? 48 : 70, 5, p);
        }
    }
}
