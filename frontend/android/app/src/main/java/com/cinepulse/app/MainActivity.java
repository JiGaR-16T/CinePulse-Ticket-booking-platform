package com.cinepulse.app;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import androidx.core.splashscreen.SplashScreen;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebChromeClient;

public class MainActivity extends BridgeActivity {

    private static final int INTRO_BG_COLOR = Color.parseColor("#0A0F1E");
    private static final long SPLASH_TIMEOUT_MS = 3000L;

    private volatile boolean introReady = false;
    private long launchStartMs = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        launchStartMs = SystemClock.uptimeMillis();
        SplashScreen splashScreen = SplashScreen.installSplashScreen(this);
        splashScreen.setKeepOnScreenCondition(
            () -> !introReady && (SystemClock.uptimeMillis() - launchStartMs) < SPLASH_TIMEOUT_MS
        );

        super.onCreate(savedInstanceState);

        // Keep window and WebView dark navy so no white flash appears before the intro renders
        getWindow().setBackgroundDrawable(new ColorDrawable(INTRO_BG_COLOR));
        getWindow().getDecorView().setBackgroundColor(INTRO_BG_COLOR);

        if (this.bridge != null && this.bridge.getWebView() != null) {
            WebView webView = this.bridge.getWebView();
            webView.setBackgroundColor(INTRO_BG_COLOR);
            webView.setWebChromeClient(
                new BridgeWebChromeClient(this.bridge) {
                    private final Bitmap transparentPoster = Bitmap.createBitmap(
                        1,
                        1,
                        Bitmap.Config.ARGB_8888
                    );

                    @Override
                    public Bitmap getDefaultVideoPoster() {
                        return transparentPoster;
                    }
                }
            );
            webView.addJavascriptInterface(new SplashBridge(), "AndroidSplash");
        } else {
            introReady = true;
        }
    }

    private final class SplashBridge {

        @JavascriptInterface
        public void markReady() {
            introReady = true;
        }
    }
}
