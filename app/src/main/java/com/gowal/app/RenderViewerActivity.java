package com.gowal.app;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.os.Bundle;
import android.net.Uri;
import android.webkit.WebChromeClient;
import android.webkit.JsResult;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.Nullable;
import androidx.activity.ComponentActivity;

import org.json.JSONObject;

public class RenderViewerActivity extends ComponentActivity {
    public static final String EXTRA_VIEWER_URL = "viewer_url";
    public static final String EXTRA_TICKET = "ticket";
    public static final String EXTRA_ROOM = "room";
    public static final String EXTRA_PROFILE_NAME = "profile_name";
    public static final String EXTRA_PROFILE_AVATAR = "profile_avatar";
    private WebView webView;
    private String viewerOrigin;
    private boolean sessionStarted;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        setContentView(webView);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportMultipleWindows(false);
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(RenderViewerActivity.this)
                    .setTitle("Demande de déconnexion")
                    .setMessage(message)
                    .setPositiveButton("Accepter", (dialog, which) -> result.confirm())
                    .setNegativeButton("Rester connecté", (dialog, which) -> result.cancel())
                    .setOnCancelListener(dialog -> result.cancel())
                    .show();
                return true;
            }
        });

        String baseUrl = getIntent().getStringExtra(EXTRA_VIEWER_URL);
        String ticket = getIntent().getStringExtra(EXTRA_TICKET);
        String room = getIntent().getStringExtra(EXTRA_ROOM);
        String name = getIntent().getStringExtra(EXTRA_PROFILE_NAME);
        String avatar = getIntent().getStringExtra(EXTRA_PROFILE_AVATAR);
        Uri viewerUri = Uri.parse(baseUrl == null ? "" : baseUrl);
        if (!"https".equalsIgnoreCase(viewerUri.getScheme()) || viewerUri.getHost() == null) {
            finish();
            return;
        }
        viewerOrigin = viewerUri.getAuthority();
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                return !"https".equalsIgnoreCase(uri.getScheme()) ||
                    !viewerOrigin.equalsIgnoreCase(uri.getAuthority());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                Uri pageUri = Uri.parse(url);
                if (sessionStarted || !"https".equalsIgnoreCase(pageUri.getScheme()) ||
                    !viewerOrigin.equalsIgnoreCase(pageUri.getAuthority())) return;
                try {
                    JSONObject profile = new JSONObject()
                        .put("name", name == null ? "Contrôleur Gowal" : name)
                        .put("avatar", avatar == null ? "" : avatar);
                    JSONObject session = new JSONObject()
                        .put("server", baseUrl.replaceFirst("^https:", "wss:") + "/ws")
                        .put("room", room)
                        .put("ticket", ticket)
                        .put("profile", profile);
                    view.evaluateJavascript(
                        "if (window.gowalStartSession) window.gowalStartSession(JSON.parse(" +
                            JSONObject.quote(session.toString()) + "));", null);
                    sessionStarted = true;
                } catch (Exception exception) {
                    finish();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    view.loadData(
                        "<meta name='viewport' content='width=device-width, initial-scale=1'>" +
                        "<body style='font:16px sans-serif;background:#090d18;color:white;padding:24px'>" +
                        "<h2>Gowal</h2><p>Impossible de charger la page Render. Vérifiez la connexion " +
                        "Internet et l'adresse du serveur, puis réessayez.</p></body>",
                        "text/html", "UTF-8");
                }
            }
        });
        webView.loadUrl(baseUrl);
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.evaluateJavascript(
                "if (window.gowalCloseSession) window.gowalCloseSession();", null);
            webView.loadUrl("about:blank");
            webView.destroy();
        }
        super.onDestroy();
    }
}
