package app.latinovibe.tv;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** LatinoVibe: la web de LatinoVibe a pantalla completa en Android TV, Fire TV y moviles, con mando y reproductor nativo. */
public class MainActivity extends Activity {
    private static final String BG = "#09060F";
    private WebView web;
    private FrameLayout root;
    private LinearLayout splash;
    private ObjectAnimator pulseX, pulseY;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean splashGone = false;
    private long lastBack = 0;

    /** Lo que la web puede pedirle a la app: abrir el reproductor nativo */
    public class Bridge {
        @JavascriptInterface
        public void play(final String json, final int index, final String mode) {
            runOnUiThread(() -> {
                Intent i = new Intent(MainActivity.this, PlayerActivity.class);
                i.putExtra("list", json);
                i.putExtra("index", index);
                i.putExtra("mode", mode);
                startActivity(i);
            });
        }

        /** La web avisa cuando ya pinto el menu: se quita la pantalla de entrada al momento */
        @JavascriptInterface
        public void ready() {
            runOnUiThread(MainActivity.this::hideSplash);
        }

        @JavascriptInterface
        public int version() {
            return 4;
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor(BG));

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor(BG));
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildSplash();
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " LatinoVibeApp/3.0");
        web.addJavascriptInterface(new Bridge(), "LVNative");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                ui.postDelayed(MainActivity.this::hideSplash, 2500);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    hideSplash();
                    view.loadDataWithBaseURL(getString(R.string.start_url),
                        "<body style='background:#09060f;color:#e2e8f0;font-family:sans-serif;text-align:center;padding:14vh 24px'>"
                            + "<h1 style='color:#fb923c'>Sin conexion</h1><p style='font-size:20px'>Revisa tu internet.</p>"
                            + "<p><button autofocus onclick='location.href=\"" + getString(R.string.start_url) + "\"' "
                            + "style='font-size:20px;color:#fff;background:#a855f7;border:0;padding:14px 36px;border-radius:99px'>Reintentar</button></p></body>",
                        "text/html", "utf-8", null);
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public android.graphics.Bitmap getDefaultVideoPoster() {
                android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.parseColor(BG));
                return b;
            }

            @Override
            public View getVideoLoadingProgressView() {
                return new View(MainActivity.this);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customCallback = callback;
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                web.setVisibility(View.GONE);
            }

            @Override
            public void onHideCustomView() {
                if (customView == null) return;
                root.removeView(customView);
                customView = null;
                web.setVisibility(View.VISIBLE);
                if (customCallback != null) customCallback.onCustomViewHidden();
            }
        });

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            web.loadUrl(getString(R.string.start_url));
        }
        ui.postDelayed(this::hideSplash, 7000);
        hideSystemBars();
    }

    /** Pantalla de entrada con el logo latiendo mientras carga la web */
    private void buildSplash() {
        splash = new LinearLayout(this);
        splash.setOrientation(LinearLayout.VERTICAL);
        splash.setGravity(Gravity.CENTER);
        splash.setBackgroundColor(Color.parseColor(BG));
        splash.setClickable(true);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        splash.addView(logo, new LinearLayout.LayoutParams(dp(112), dp(112)));

        TextView name = new TextView(this);
        name.setText("latinovibe");
        name.setTextColor(Color.WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 36);
        name.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        name.setLetterSpacing(-0.02f);
        name.setPadding(0, dp(22), 0, dp(6));
        splash.addView(name);
        // el nombre con el degradado de la marca: naranja, rosa y violeta
        name.post(() -> {
            float w = name.getPaint().measureText(name.getText().toString());
            name.getPaint().setShader(new android.graphics.LinearGradient(0, 0, w, 0,
                new int[]{Color.parseColor("#FBBF24"), Color.parseColor("#F97316"), Color.parseColor("#EC4899"), Color.parseColor("#A855F7")},
                new float[]{0f, 0.38f, 0.68f, 1f},
                android.graphics.Shader.TileMode.CLAMP));
            name.invalidate();
        });

        TextView sub = new TextView(this);
        sub.setText("TV en vivo, peliculas y series");
        sub.setTextColor(Color.parseColor("#94A3B8"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        splash.addView(sub);

        root.addView(splash, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        pulseX = ObjectAnimator.ofFloat(logo, View.SCALE_X, 1f, 1.06f);
        pulseY = ObjectAnimator.ofFloat(logo, View.SCALE_Y, 1f, 1.06f);
        for (ObjectAnimator a : new ObjectAnimator[]{pulseX, pulseY}) {
            a.setDuration(800);
            a.setRepeatCount(ObjectAnimator.INFINITE);
            a.setRepeatMode(ObjectAnimator.REVERSE);
            a.setInterpolator(new AccelerateDecelerateInterpolator());
            a.start();
        }
    }

    private void hideSplash() {
        if (splashGone || splash == null) return;
        splashGone = true;
        splash.animate().alpha(0f).setDuration(220).withEndAction(() -> {
            if (pulseX != null) pulseX.cancel();
            if (pulseY != null) pulseY.cancel();
            root.removeView(splash);
            splash = null;
            web.requestFocus();
        }).start();
    }

    private void hideSystemBars() {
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
        if (hasFocus) hideSystemBars();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    /** Atras: primero la web cierra lo que tenga abierto; luego historial; luego salir con doble pulsacion */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.getRepeatCount() == 0) {
            if (customView != null) {
                web.getWebChromeClient().onHideCustomView();
                return true;
            }
            web.evaluateJavascript(
                "(function(){var e=new CustomEvent('lv-back',{cancelable:true});window.dispatchEvent(e);return e.defaultPrevented;})()",
                value -> {
                    if ("true".equals(value)) return;
                    if (web.canGoBack()) {
                        web.goBack();
                    } else {
                        long now = System.currentTimeMillis();
                        if (now - lastBack < 2000) {
                            finish();
                        } else {
                            lastBack = now;
                            Toast.makeText(MainActivity.this, "Pulsa Atras otra vez para salir", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        web.destroy();
        super.onDestroy();
    }
}
