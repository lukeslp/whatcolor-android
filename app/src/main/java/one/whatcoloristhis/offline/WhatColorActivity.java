/*
 * File Purpose: The launcher activity of the offline app. It shows the web
 *   app that is packed inside the APK and never touches the network.
 * Primary Components: a WebView on the app's own asset origin, the request
 *   filter, the camera permission hand-off, the file chooser, and the
 *   share / save bridge (ShellBridge).
 * Inputs/Outputs: launcher and app-shortcut intents in; the page from
 *   assets/www out. Links to other sites open in the person's browser.
 */
package one.whatcoloristhis.offline;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.MimeTypeMap;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class WhatColorActivity extends AppCompatActivity {

    /** The page's origin. Nothing is fetched from this host: every request to it is answered from assets/www. */
    static final String APP_ORIGIN = "https://" + WebViewAssetLoader.DEFAULT_DOMAIN;
    private static final String START_URL = APP_ORIGIN + "/index.html";
    /** Where root-relative links to pages that are not in the APK lead, in the browser. */
    private static final String WEBSITE = "https://whatcoloristhis.one";
    private static final String WEB_FOLDER = "www";
    private static final Set<String> TABS =
            Collections.unmodifiableSet(new HashSet<>(Arrays.asList("camera", "upload", "saved", "random")));

    private static long lastRenderProcessGone;

    private WebView webView;
    private WebViewAssetLoader assetLoader;
    private Set<String> webFiles = Collections.emptySet();
    private OnBackPressedCallback backInPage;
    private boolean dialogOpen;
    private ShellBridge bridge;
    private PermissionRequest pendingCamera;
    private ValueCallback<Uri[]> pendingFiles;

    private final ActivityResultLauncher<String> cameraPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                PermissionRequest request = pendingCamera;
                pendingCamera = null;
                if (request == null) return;
                if (granted) request.grant(new String[] { PermissionRequest.RESOURCE_VIDEO_CAPTURE });
                else request.deny();
            });

    private final ActivityResultLauncher<Intent> fileChooser =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                ValueCallback<Uri[]> callback = pendingFiles;
                pendingFiles = null;
                if (callback == null) return;
                callback.onReceiveValue(
                        WebChromeClient.FileChooserParams.parseResult(result.getResultCode(), result.getData()));
            });

    // Both WebView features used here are checked at the top; lint does not follow the early return.
    @SuppressLint({"RequiresFeature", "SetJavaScriptEnabled"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#1a1a1a"));
        setContentView(root);
        // Android 15 and later draw the app under the status and navigation
        // bars. Keep the page clear of them, of a display cutout and of the
        // keyboard; the dark window background shows behind the bars.
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout()
                    | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        // The page is told it runs inside this shell by a script that runs
        // before its own, and talks to the shell over a channel that only
        // the app's own origin can use. Both need a WebView from 2020 or later.
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            showWebViewTooOld(root);
            return;
        }

        try {
            String[] names = getAssets().list(WEB_FOLDER);
            webFiles = names == null ? Collections.emptySet() : new HashSet<>(Arrays.asList(names));
        } catch (IOException e) {
            webFiles = Collections.emptySet();
        }

        final WebViewAssetLoader.AssetsPathHandler assets = new WebViewAssetLoader.AssetsPathHandler(this);
        assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/", path -> assets.handle(WEB_FOLDER + "/" + (path.isEmpty() ? "index.html" : path)))
                .build();

        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#1a1a1a"));
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        // Saved colors and settings live in the page's localStorage, which
        // the WebView keeps in the app's private data between launches.
        settings.setDomStorageEnabled(true);
        // The camera preview is a <video> the page starts by itself.
        settings.setMediaPlaybackRequiresUserGesture(false);
        // No network, stated here as well as by the missing INTERNET
        // permission, and no way to read files or content providers by URL.
        settings.setBlockNetworkLoads(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportMultipleWindows(false);
        settings.setGeolocationEnabled(false);

        Set<String> appOriginOnly = Collections.singleton(APP_ORIGIN);
        bridge = new ShellBridge(this, webView);
        WebViewCompat.addWebMessageListener(webView, ShellBridge.JS_NAME, appOriginOnly, bridge);
        WebViewCompat.addDocumentStartJavaScript(webView, readAsset("shell.js"), appOriginOnly);

        webView.setWebViewClient(new PageClient());
        webView.setWebChromeClient(new ChromeClient());

        backInPage = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                if (dialogOpen) {
                    webView.evaluateJavascript("window.dispatchEvent(new Event('android-back'))", null);
                } else if (webView.canGoBack()) {
                    webView.goBack();
                }
            }
        };
        getOnBackPressedDispatcher().addCallback(this, backInPage);

        String tab = tabFrom(getIntent());
        webView.loadUrl(tab == null ? START_URL : START_URL + "?tab=" + tab);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // An app shortcut while the app is open: the page follows #tab=...
        String tab = tabFrom(intent);
        if (tab != null && webView != null) {
            webView.evaluateJavascript("location.hash = '#tab=" + tab + "';", null);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onStop() {
        // The page stops the camera when it is hidden; pausing the WebView
        // makes sure nothing keeps running behind another app.
        if (webView != null) webView.onPause();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (pendingCamera != null) {
            pendingCamera.deny();
            pendingCamera = null;
        }
        if (pendingFiles != null) {
            pendingFiles.onReceiveValue(null);
            pendingFiles = null;
        }
        if (webView != null) {
            ((ViewGroup) webView.getParent()).removeView(webView);
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    /** The tab an app shortcut asks for (whatcolor://open?tab=camera), or null. */
    private static String tabFrom(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        if (data == null || !data.isHierarchical()) return null;
        String tab = data.getQueryParameter("tab");
        return tab != null && TABS.contains(tab) ? tab : null;
    }

    private static boolean isAppOrigin(Uri url) {
        return url != null && "https".equals(url.getScheme())
                && WebViewAssetLoader.DEFAULT_DOMAIN.equals(url.getHost())
                && url.getPort() == -1;
    }

    /** True for a page that is inside the APK: "/" or a file in assets/www. */
    private boolean isBundledPage(Uri url) {
        String path = url.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) return true;
        return webFiles.contains(path.substring(1));
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("missing asset " + name, e);
        }
    }

    private void showWebViewTooOld(FrameLayout root) {
        TextView message = new TextView(this);
        message.setText(R.string.webview_too_old);
        message.setTextColor(Color.WHITE);
        message.setTextSize(18);
        message.setGravity(Gravity.CENTER);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        message.setPadding(pad, pad, pad, pad);
        root.addView(message, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Opens a link in the person's browser or mail app. Only ever called for a link they tapped. */
    void openOutside(Uri url) {
        Intent view = new Intent(Intent.ACTION_VIEW, url);
        view.addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            startActivity(view);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app_for_link, Toast.LENGTH_LONG).show();
        }
    }

    // Page dialogs don't add WebView history entries. At the root Android handles Back.
    void setDialogOpen(boolean open) {
        dialogOpen = open;
        backInPage.setEnabled(open || webView.canGoBack());
    }

    private final class PageClient extends WebViewClient {
        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            setDialogOpen(false);
        }


        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (isAppOrigin(url)) {
                WebResourceResponse bundled = assetLoader.shouldInterceptRequest(url);
                if (bundled != null) return bundled;
            }
            // Everything else is refused here, before the network stack.
            return new WebResourceResponse("text/plain", "utf-8", 403, "Not in the app",
                    Collections.<String, String>emptyMap(), new ByteArrayInputStream(new byte[0]));
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (isAppOrigin(url) && isBundledPage(url)) return false;
            // Leaving the app takes a tap. A script cannot send anyone to the browser.
            if (!request.hasGesture()) return true;
            String scheme = url.getScheme();
            if (isAppOrigin(url)) {
                // A root-relative link to a page that exists only on the website.
                Uri.Builder site = Uri.parse(WEBSITE).buildUpon().encodedPath(url.getEncodedPath());
                if (url.getEncodedQuery() != null) site.encodedQuery(url.getEncodedQuery());
                openOutside(site.build());
            } else if ("https".equals(scheme) || "http".equals(scheme) || "mailto".equals(scheme)) {
                openOutside(url);
            }
            return true;
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            setDialogOpen(dialogOpen);
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // The system took the page's process (low memory) or it crashed.
            // Start the screen again instead of letting the app die with it,
            // unless that just happened: then close rather than loop.
            long now = SystemClock.elapsedRealtime();
            boolean again = lastRenderProcessGone != 0 && now - lastRenderProcessGone < 10_000;
            lastRenderProcessGone = now;
            if (again) finish();
            else recreate();
            return true;
        }
    }

    private final class ChromeClient extends WebChromeClient {

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            String[] resources = request.getResources();
            boolean cameraOnly = resources.length == 1
                    && PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resources[0]);
            if (!cameraOnly || !isAppOrigin(request.getOrigin())) {
                request.deny();
                return;
            }
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                request.grant(resources);
                return;
            }
            // First use of the Camera tab: Android asks the person.
            if (pendingCamera != null) pendingCamera.deny();
            pendingCamera = request;
            cameraPermission.launch(Manifest.permission.CAMERA);
        }

        @Override
        public void onPermissionRequestCanceled(PermissionRequest request) {
            if (request == pendingCamera) pendingCamera = null;
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (pendingFiles != null) pendingFiles.onReceiveValue(null);
            pendingFiles = callback;
            try {
                fileChooser.launch(chooserIntent(params));
            } catch (ActivityNotFoundException e) {
                pendingFiles = null;
                callback.onReceiveValue(null);
                Toast.makeText(WhatColorActivity.this, R.string.no_file_picker, Toast.LENGTH_LONG).show();
            }
            return true;
        }
    }

    /**
     * The system picker for one of the page's file inputs: a photo for
     * Upload (accept="image/*"), a JSON file for Import
     * (accept=".json,application/json"). The page reads the chosen file
     * itself; no storage permission is involved.
     */
    private static Intent chooserIntent(WebChromeClient.FileChooserParams params) {
        Set<String> types = new LinkedHashSet<>();
        for (String accept : params.getAcceptTypes()) {
            if (accept == null) continue;
            String type = accept.trim().toLowerCase(java.util.Locale.ROOT);
            if (type.startsWith(".")) {
                type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.substring(1));
            }
            if (type != null && type.contains("/")) types.add(type);
        }
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        List<String> list = new ArrayList<>(types);
        if (list.size() == 1) {
            pick.setType(list.get(0));
        } else {
            pick.setType("*/*");
            if (!list.isEmpty()) pick.putExtra(Intent.EXTRA_MIME_TYPES, list.toArray(new String[0]));
        }
        return pick;
    }
}
