package app.latinovibe.tv;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Reproductor nativo de LatinoVibe: canales en vivo y peliculas/series con mando de TV. */
public class PlayerActivity extends Activity {
    private ExoPlayer player;
    private FrameLayout root;
    private SurfaceView surface;
    private ImageView spinner;
    private LinearLayout top, bottom, seekRow, buttons;
    private TextView titleView, posView, durView, errorView, banner, btnPlay;
    private SeekBar seek;
    private JSONArray list;
    private int index;
    private boolean live;
    private boolean errorShown = false;
    private int retries = 0;
    // via rapida de los canales: el video llega directo (MPEG-TS) y abre en 1-2 s; si no le vale al aparato se usa HLS
    private boolean tsMode = false;
    private int tsRetries = 0;
    private int vw = 0, vh = 0;
    private boolean overlayOn = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideOverlay = () -> setOverlay(false);
    private final Runnable hideBanner = () -> banner.setVisibility(View.GONE);
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            ui.postDelayed(this, 500);
        }
    };

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try {
            list = new JSONArray(getIntent().getStringExtra("list"));
        } catch (Exception e) {
            finish();
            return;
        }
        index = Math.max(0, Math.min(list.length() - 1, getIntent().getIntExtra("index", 0)));
        live = "live".equals(getIntent().getStringExtra("mode"));
        buildUi();
        setContentView(root);
        initPlayer();
        load();
        ui.post(tick);
        hideBars();
    }

    // ---------- interfaz ----------
    private TextView pill(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(22), dp(10), dp(22), dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(30));
        g.setColor(Color.parseColor("#33FFFFFF"));
        t.setBackground(g);
        t.setClickable(true);
        t.setOnClickListener(v -> {
            l.onClick(v);
            showOverlay();
        });
        return t;
    }

    private GradientDrawable fade(boolean topDown) {
        return new GradientDrawable(topDown ? GradientDrawable.Orientation.TOP_BOTTOM : GradientDrawable.Orientation.BOTTOM_TOP,
            new int[]{Color.parseColor("#E6000000"), Color.TRANSPARENT});
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        root.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> fit());
        root.setOnClickListener(v -> toggleOverlay());

        spinner = new ImageView(this);
        spinner.setImageResource(R.drawable.ic_launcher);
        root.addView(spinner, new FrameLayout.LayoutParams(dp(110), dp(110), Gravity.CENTER));
        android.animation.ObjectAnimator ax = android.animation.ObjectAnimator.ofFloat(spinner, View.SCALE_X, 1f, 1.15f);
        android.animation.ObjectAnimator ay = android.animation.ObjectAnimator.ofFloat(spinner, View.SCALE_Y, 1f, 1.15f);
        for (android.animation.ObjectAnimator a : new android.animation.ObjectAnimator[]{ax, ay}) {
            a.setDuration(800);
            a.setRepeatCount(android.animation.ObjectAnimator.INFINITE);
            a.setRepeatMode(android.animation.ObjectAnimator.REVERSE);
            a.start();
        }

        // barra de arriba: titulo
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(32), dp(22), dp(32), dp(44));
        top.setBackground(fade(true));
        TextView back = pill("< Volver", v -> finish());
        top.addView(back);
        titleView = new TextView(this);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setPadding(dp(18), 0, 0, 0);
        top.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(top, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // barra de abajo: progreso y botones
        bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(32), dp(48), dp(32), dp(24));
        bottom.setBackground(fade(false));

        seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        posView = new TextView(this);
        posView.setTextColor(Color.WHITE);
        posView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        posView.setText("0:00");
        seekRow.addView(posView, new LinearLayout.LayoutParams(dp(70), ViewGroup.LayoutParams.WRAP_CONTENT));
        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.setFocusable(false);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser && !live) {
                    long end = player.getDuration() != C.TIME_UNSET ? player.getDuration() : Math.max(player.getBufferedPosition(), 1);
                    player.seekTo(end * p / 1000);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                ui.removeCallbacks(hideOverlay);
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                showOverlay();
            }
        });
        seekRow.addView(seek, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        durView = new TextView(this);
        durView.setTextColor(Color.parseColor("#CBD5E1"));
        durView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        durView.setGravity(Gravity.END);
        seekRow.addView(durView, new LinearLayout.LayoutParams(dp(80), ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.addView(seekRow);

        buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        buttons.setPadding(0, dp(14), 0, 0);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gap.setMargins(dp(8), 0, dp(8), 0);
        if (live) {
            buttons.addView(pill("Canal anterior", v -> zap(-1)), gap);
            btnPlay = pill("Pausa", v -> togglePlay());
            buttons.addView(btnPlay, gap);
            buttons.addView(pill("Canal siguiente", v -> zap(1)), gap);
            seekRow.setVisibility(View.GONE);
        } else {
            buttons.addView(pill("-10 s", v -> seekBy(-10000)), gap);
            btnPlay = pill("Pausa", v -> togglePlay());
            buttons.addView(btnPlay, gap);
            buttons.addView(pill("+10 s", v -> seekBy(10000)), gap);
            if (list.length() > 1) buttons.addView(pill("Siguiente", v -> next()), gap);
        }
        bottom.addView(buttons);
        TextView hint = new TextView(this);
        hint.setTextColor(Color.parseColor("#94A3B8"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(10), 0, 0);
        hint.setText(live ? "Arriba y abajo: cambiar de canal   OK: pausa   Atras: salir" : "Izquierda y derecha: -10 s / +10 s   OK: pausa   Atras: salir");
        bottom.addView(hint);
        root.addView(bottom, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // cartel del canal, como en la tele
        banner = new TextView(this);
        banner.setTextColor(Color.WHITE);
        banner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        banner.setTypeface(Typeface.DEFAULT_BOLD);
        banner.setPadding(dp(26), dp(14), dp(26), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(Color.parseColor("#CC1E1033"));
        bg.setStroke(dp(2), Color.parseColor("#FB923C"));
        banner.setBackground(bg);
        banner.setVisibility(View.GONE);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        bl.setMargins(dp(40), 0, 0, dp(48));
        root.addView(banner, bl);

        errorView = new TextView(this);
        errorView.setTextColor(Color.WHITE);
        errorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(dp(40), dp(24), dp(40), dp(24));
        GradientDrawable eg = new GradientDrawable();
        eg.setCornerRadius(dp(20));
        eg.setColor(Color.parseColor("#E6000000"));
        errorView.setBackground(eg);
        errorView.setVisibility(View.GONE);
        errorView.setOnClickListener(v -> retry());
        root.addView(errorView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        setOverlay(false);
    }

    // ---------- reproductor ----------
    private void initPlayer() {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20000)
            .setReadTimeoutMs(60000);
        player = new ExoPlayer.Builder(this)
            .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
            .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(15000, 60000, 1000, 2500).build())
            .setSeekBackIncrementMs(10000)
            .setSeekForwardIncrementMs(10000)
            .build();
        player.setVideoSurfaceView(surface);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                spinner.setVisibility(state == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
                if (state == Player.STATE_READY) {
                    retries = 0;
                    hideError();
                }
                if (state == Player.STATE_ENDED && !live) next();
            }

            @Override
            public void onIsPlayingChanged(boolean playing) {
                if (btnPlay != null) btnPlay.setText(playing ? "Pausa" : "Reproducir");
            }

            @Override
            public void onVideoSizeChanged(VideoSize v) {
                vw = (int) (v.width * (v.pixelWidthHeightRatio > 0 ? v.pixelWidthHeightRatio : 1f));
                vh = v.height;
                fit();
            }

            @Override
            public void onTracksChanged(Tracks tracks) {
                if (!tsMode) return;
                // si el canal trae un audio o un video que este aparato no sabe reproducir, se pasa a HLS (que lo convierte)
                boolean hasAudio = false, audioOk = false, hasVideo = false, videoOk = false;
                for (Tracks.Group g : tracks.getGroups()) {
                    if (g.getType() == C.TRACK_TYPE_AUDIO) {
                        hasAudio = true;
                        if (g.isSupported()) audioOk = true;
                    } else if (g.getType() == C.TRACK_TYPE_VIDEO) {
                        hasVideo = true;
                        if (g.isSupported()) videoOk = true;
                    }
                }
                if ((hasAudio && !audioOk) || (hasVideo && !videoOk)) load(false);
            }

            @Override
            public void onPlayerError(PlaybackException e) {
                if (tsMode) {
                    Throwable cause = e.getCause();
                    boolean http = cause instanceof HttpDataSource.InvalidResponseCodeException;
                    if (http || tsRetries >= 1) {
                        load(false);
                    } else {
                        tsRetries++;
                        ui.postDelayed(() -> {
                            if (player != null) {
                                player.prepare();
                                player.play();
                            }
                        }, 800);
                    }
                    return;
                }
                if (retries < 2) {
                    retries++;
                    ui.postDelayed(() -> {
                        if (player != null) {
                            player.prepare();
                            player.play();
                        }
                    }, 1500);
                } else {
                    showError((live ? "Este canal no emite ahora mismo" : "No se pudo reproducir este titulo ahora mismo") + "\n(" + e.getErrorCodeName() + ")");
                }
            }
        });
    }

    private void load() {
        load(true);
    }

    private void load(boolean tryTs) {
        try {
            JSONObject o = list.getJSONObject(index);
            String name = o.optString("name", "");
            titleView.setText(name);
            String url = o.getString("url");
            boolean ts = live && tryTs && url.contains("/app-api/manifest/");
            tsMode = ts;
            tsRetries = 0;
            MediaItem.Builder mb = new MediaItem.Builder();
            if (ts) {
                mb.setUri(url.replace("/app-api/manifest/", "/app-api/live-ts/") + "?any=1").setMimeType(MimeTypes.VIDEO_MP2T);
            } else {
                mb.setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8)
                    .setLiveConfiguration(new MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build());
            }
            MediaItem item = mb.build();
            retries = 0;
            hideError();
            spinner.setVisibility(View.VISIBLE);
            if (live) player.setMediaItem(item);
            else player.setMediaItem(item, 0L);
            player.prepare();
            player.setPlayWhenReady(true);
            showBanner(live ? (index + 1) + "   " + name : name);
            showOverlay();
        } catch (Exception e) {
            showError("No se pudo abrir");
        }
    }

    private void fit() {
        if (vw <= 0 || vh <= 0 || root.getWidth() <= 0) return;
        float s = Math.min(root.getWidth() / (float) vw, root.getHeight() / (float) vh);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surface.getLayoutParams();
        int w = Math.round(vw * s), h = Math.round(vh * s);
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            surface.setLayoutParams(lp);
        }
    }

    private void zap(int d) {
        if (list.length() < 2) return;
        index = (index + d + list.length()) % list.length();
        load();
    }

    private void next() {
        if (index + 1 < list.length()) {
            index++;
            load();
        } else if (!live) {
            finish();
        }
    }

    private void togglePlay() {
        if (player.isPlaying()) player.pause();
        else player.play();
    }

    private void seekBy(long ms) {
        long pos = Math.max(0, player.getCurrentPosition() + ms);
        long dur = player.getDuration();
        if (dur != C.TIME_UNSET) pos = Math.min(pos, dur - 1000);
        else pos = Math.min(pos, Math.max(player.getBufferedPosition(), 0));
        player.seekTo(Math.max(0, pos));
        showOverlay();
    }

    private void retry() {
        retries = 0;
        hideError();
        player.prepare();
        player.play();
    }

    // ---------- avisos y barras ----------
    private void showBanner(String t) {
        banner.setText(t);
        banner.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideBanner);
        ui.postDelayed(hideBanner, 3500);
    }

    private void showError(String t) {
        errorShown = true;
        errorView.setText(t + "\n\nPulsa OK para reintentar");
        errorView.setVisibility(View.VISIBLE);
        spinner.setVisibility(View.GONE);
    }

    private void hideError() {
        errorShown = false;
        errorView.setVisibility(View.GONE);
    }

    private void setOverlay(boolean on) {
        overlayOn = on;
        top.setVisibility(on ? View.VISIBLE : View.GONE);
        bottom.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void showOverlay() {
        setOverlay(true);
        ui.removeCallbacks(hideOverlay);
        ui.postDelayed(hideOverlay, 4500);
    }

    private void toggleOverlay() {
        if (overlayOn) setOverlay(false);
        else showOverlay();
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec) : String.format(Locale.US, "%d:%02d", m, sec);
    }

    private void updateProgress() {
        if (player == null || live) return;
        long pos = player.getCurrentPosition();
        long dur = player.getDuration();
        posView.setText(fmt(pos));
        if (dur != C.TIME_UNSET && dur > 0) {
            durView.setText(fmt(dur));
            seek.setProgress((int) (pos * 1000 / dur));
        } else {
            long buf = Math.max(player.getBufferedPosition(), pos + 1);
            durView.setText("");
            seek.setProgress((int) (pos * 1000 / buf));
        }
        seek.setSecondaryProgress((int) (Math.min(1f, player.getBufferedPosition() / (float) Math.max(1, dur != C.TIME_UNSET ? dur : player.getBufferedPosition())) * 1000));
    }

    // ---------- mando ----------
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            switch (k) {
                case KeyEvent.KEYCODE_BACK:
                    finish();
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                case KeyEvent.KEYCODE_SPACE:
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    if (e.getRepeatCount() > 0) return true;
                    if (errorShown) {
                        retry();
                    } else {
                        togglePlay();
                        showOverlay();
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    if (!live) seekBy(-10000L * (1 + Math.min(e.getRepeatCount() / 4, 8)));
                    else showOverlay();
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    if (!live) seekBy(10000L * (1 + Math.min(e.getRepeatCount() / 4, 8)));
                    else showOverlay();
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                case KeyEvent.KEYCODE_CHANNEL_UP:
                    if (e.getRepeatCount() > 0) return true;
                    if (live) zap(-1);
                    else showOverlay();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                case KeyEvent.KEYCODE_CHANNEL_DOWN:
                    if (e.getRepeatCount() > 0) return true;
                    if (live) zap(1);
                    else showOverlay();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                    next();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    zap(-1);
                    return true;
                default:
                    break;
            }
        } else if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
            || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (player != null) player.pause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
