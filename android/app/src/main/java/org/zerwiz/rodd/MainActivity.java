package org.zerwiz.rodd;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Rödd on the phone: one window over the live page, with the microphone a page cannot grant itself.
 *
 * <p>What this shell must not do, and therefore does not:
 *
 * <ul>
 *   <li>It keeps nothing of its own. There is no store, no log, no upload. The only thing that
 *       survives a close is the hall's own sign-in cookie, which the WebView keeps because the
 *       person signed in once and should not have to sign in again.
 *   <li>It never asks for a permission before the page asks for it: the microphone is requested at
 *       the moment Rödd's own interface wants to listen, so the prompt arrives with a reason.
 *   <li>It loads nothing but https, and it opens no second window.
 * </ul>
 *
 * <p>Plan 420 chose this shape over a Trusted Web Activity and over Capacitor; the reasons are in
 * android/README.md and in the plan's CHANGE LOG. In short: phases 2 to 4 need a bridge into the
 * page (text into a focused field, screen frames into the voice session), and a plain WebView is
 * the only shell that grants one without asking the page to adopt somebody else's client library.
 */
public class MainActivity extends Activity {

    /** The page's microphone request, held while Android's own permission dialog is answered. */
    private static final int ASK_MIC = 11;

    private WebView web;
    private ProgressBar progress;
    private TextView note;
    private PermissionRequest heldMicAsk;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);

        web = findViewById(R.id.web);
        progress = findViewById(R.id.progress);
        note = findViewById(R.id.note);

        configure(web.getSettings());

        // The hall's sign-in lives in this WebView's cookie jar: accept them, accept the ones a
        // sign-in flow sets from another host on the way, and write them to disk on every page end
        // so a closed app still remembers the person.
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);

        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setWebViewClient(new Page());
        web.setWebChromeClient(new Chrome());
        // The page's settings show "Get the Android app"; inside the app it shows this app's own version
        // beside the newest build, so a newer one is plain to see (plan 420). The version is all it gives.
        web.addJavascriptInterface(new Bridge(), "RoddAndroid");
        // A download (the app's own .apk from the settings) belongs to the phone's browser, which can
        // hand it to the installer; this window cannot.
        web.setDownloadListener((url, agent, disposition, type, length) -> handToSystem(Uri.parse(url)));
        if (BuildConfig.DEBUG) {
            // Only in a debug build, and only so the window can be inspected while it is proved.
            WebView.setWebContentsDebuggingEnabled(true);
        }

        note.setOnClickListener(v -> load());

        if (state == null && !Prefs.setupSeen(this)) {
            // The first open after install: the phone powers want two switches, and only he can turn them on.
            startActivity(new Intent(this, SetupActivity.class));
        }

        if (takeSignIn(getIntent())) {
            // The app was closed while the browser signed in: the code it brought back opens the page.
        } else if (state != null && web.restoreState(state) != null) {
            // The window was recreated, not opened: leave it where the person had it.
        } else {
            load();
        }
    }

    private void configure(WebSettings s) {
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        // Rödd speaks first: its voice must start on the page's own cue, not on a tap.
        s.setMediaPlaybackRequiresUserGesture(false);
        if (BuildConfig.CHROME_LIKE_UA) {
            // An embedded WebView announces itself with "; wv" and "Version/4.0", and Google's
            // sign-in refuses exactly that marker. The hall signs in through Google, so the shell
            // presents the same engine without the marker it objects to (README, "the sign-in").
            String ua = s.getUserAgentString();
            if (ua != null) {
                s.setUserAgentString(ua.replace("; wv", "").replace(" Version/4.0", ""));
            }
        }
    }

    private void load() {
        note.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
        web.loadUrl(BuildConfig.RODD_URL);
    }

    // ---- the window ------------------------------------------------------------------------

    private final class Page extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            String scheme = uri.getScheme() == null ? "" : uri.getScheme();
            if (uri.getPath() != null && uri.getPath().endsWith(".apk")) {
                return handToSystem(uri);   // the app's own build: the browser downloads, the installer installs
            }
            if (AppSignIn.isHallStart(uri, BuildConfig.RODD_URL)) {
                signInInBrowser(uri);
                return true;
            }
            if (scheme.equals("http") || scheme.equals("https")) {
                // Every host on the way — the hall, the identity provider, the page itself — stays
                // in this window, because that is how one sign-in is carried.
                return false;
            }
            return handToSystem(uri);
        }

        /** Some WebViews report a redirect only here; the same road, and one tab either way. */
        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
            if (url != null && AppSignIn.isHallStart(Uri.parse(url), BuildConfig.RODD_URL)) {
                view.stopLoading();
                signInInBrowser(Uri.parse(url));
            }
        }

        /** The script is idempotent, so it also runs as soon as the page is visible: a redirect may end late. */
        @Override
        public void onPageCommitVisible(WebView view, String url) {
            phonePage(view, url);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            CookieManager.getInstance().flush();
            phonePage(view, url);
            progress.setVisibility(View.GONE);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (!request.isForMainFrame()) {
                return;   // one picture that failed is not the page failing
            }
            CookieManager.getInstance().flush();
            progress.setVisibility(View.GONE);
            note.setText(online() ? R.string.out_of_reach : R.string.out_of_reach_offline);
            note.setVisibility(View.VISIBLE);
            web.setVisibility(View.GONE);
        }
    }

    private final class Chrome extends WebChromeClient {

        @Override
        public void onProgressChanged(WebView view, int percent) {
            if (percent >= 100) {
                progress.setVisibility(View.GONE);
                return;
            }
            progress.setVisibility(View.VISIBLE);
            progress.setProgress(percent);
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            // Only Rödd's own page may listen; a link, an identity provider or any other site is refused.
            if (!Origins.same(String.valueOf(request.getOrigin()), BuildConfig.RODD_URL)) {
                request.deny();
                return;
            }
            for (String resource : request.getResources()) {
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                    askMicrophone(request);
                    return;
                }
            }
            // The camera and the screen are phases 3 and 4; until they are built, a page asking
            // for them is answered honestly rather than silently granted.
            request.deny();
        }
    }

    // ---- the microphone --------------------------------------------------------------------

    /** The page wants to listen. Android is asked once, and the page's request is answered after. */
    private void askMicrophone(PermissionRequest request) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            request.grant(new String[] { PermissionRequest.RESOURCE_AUDIO_CAPTURE });
            return;
        }
        if (heldMicAsk != null) {
            heldMicAsk.deny();     // a second ask replaces the first; nobody is left waiting
        }
        heldMicAsk = request;
        requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, ASK_MIC);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] granted) {
        if (code != ASK_MIC || heldMicAsk == null) {
            return;
        }
        PermissionRequest request = heldMicAsk;
        heldMicAsk = null;
        if (granted.length > 0 && granted[0] == PackageManager.PERMISSION_GRANTED) {
            request.grant(new String[] { PermissionRequest.RESOURCE_AUDIO_CAPTURE });
            return;
        }
        request.deny();
        if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            // Refused for good: the dialog will not appear again, so the only road left is the
            // app's own settings page. Says so, and opens it.
            new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage("Rödd cannot hear you without the microphone.\n\n"
                          + "Turn it on for Rödd in Settings, then speak again.")
                .setPositiveButton("Open settings", (d, w) -> {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                          Uri.fromParts("package", getPackageName(), null));
                    startActivity(i);
                })
                .setNegativeButton("Not now", null)
                .show();
        }
    }

    // ---- the sign-in -----------------------------------------------------------------------

    /** Google will not sign a person in inside this window, so the hall's sign-in opens in the browser. */
    private void signInInBrowser(Uri start) {
        boolean opened = AppSignIn.begin(this, start, BuildConfig.RODD_URL);
        progress.setVisibility(View.GONE);
        note.setText(opened ? R.string.signin_in_browser : R.string.signin_no_browser);
        note.setVisibility(View.VISIBLE);
        web.setVisibility(View.GONE);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        takeSignIn(intent);
    }

    private boolean takeSignIn(Intent intent) {
        if (!AppSignIn.finish(this, intent, web)) {
            return false;
        }
        note.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
        return true;
    }

    // ---- the menu --------------------------------------------------------------------------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(R.id.action_help).setTitle(HelpService.running ? "Stop Help me (Rödd sees your screen)"
                                                                     : getString(R.string.menu_help));
        // The password road exists only where the build was told where it is.
        menu.findItem(R.id.action_signin).setVisible(!BuildConfig.HALL_LOGIN_URL.isEmpty());
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_help) {
            startActivity(new Intent(this, HelpActivity.class));
            return true;
        }
        if (id == R.id.action_powers) {
            startActivity(new Intent(this, SetupActivity.class));
            return true;
        }
        if (id == R.id.action_reload) {
            load();
            return true;
        }
        if (id == R.id.action_signin) {
            // The hall's own password road, in this window, so the cookie it sets is the one the
            // page will be answered with. A Google sign-in begun here is what the marker above is
            // for; this is the road that needs no identity provider at all.
            web.loadUrl(BuildConfig.HALL_LOGIN_URL);
            return true;
        }
        if (id == R.id.action_browser) {
            String url = web.getUrl() == null ? BuildConfig.RODD_URL : web.getUrl();
            return handToSystem(Uri.parse(url));
        }
        if (id == R.id.action_about) {
            new AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage("Rödd " + BuildConfig.VERSION_NAME + ", the voice window on this phone.\n\n"
                          + "It opens " + BuildConfig.RODD_URL + " and adds what a page cannot "
                          + "have: the microphone, and a microphone beside every text field on the "
                          + "phone (Phone powers, in this menu), and Help me: Rödd sees your screen, "
                          + "only after you allow it each time, and tells you what to tap.\n\n"
                          + "It stores nothing of its own, and keeps no copy of your voice, your "
                          + "screen or your conversations.")
                .setPositiveButton("Close", null)
                .show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    // ---- the window's own life -------------------------------------------------------------

    @Override
    protected void onPause() {
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        // the always-on ear he turned on comes back when the app does (a reboot, a kill)
        if (Prefs.alwaysOn(this) && ListenService.instance == null
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ListenService.start(this);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    /** What the page may ask the app: its version, and nothing else. */
    private final class Bridge {
        @JavascriptInterface
        public String version() {
            return BuildConfig.VERSION_NAME;
        }

        /** The page's settings button: the phone's own settings open instead of the desktop dialog. */
        @JavascriptInterface
        public void openSettings() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, SetupActivity.class)));
        }
    }

    /**
     * Rödd's own page only: its settings button opens the phone settings, and the desktop-only fields stay
     * hidden (assets/phone-page.js). A page from any other host gets nothing.
     */
    private void phonePage(WebView view, String url) {
        if (url == null || !Origins.same(url, BuildConfig.RODD_URL)) {
            return;
        }
        try (java.io.InputStream in = getAssets().open("phone-page.js")) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
            }
            view.evaluateJavascript(out.toString("UTF-8"), null);
        } catch (java.io.IOException ignored) {
            // the page stays as it is; the menu still opens the phone settings
        }
    }

    // ---- small hands -----------------------------------------------------------------------

    private boolean online() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm == null) {
            return true;
        }
        NetworkInfo info = cm.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    /** A link or a number the window cannot answer itself: the phone's own app gets it. */
    private boolean handToSystem(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException ignored) {
            // Nothing on this phone claims the scheme. The window stays where it was.
        }
        return true;
    }
}
