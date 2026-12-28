package fkg.localization;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class GameLocalization {
    private static final String TAG = "FKG-Localization";
    private static final String HOST = "dugrqaqinbtcq.cloudfront.net";
    private static final String PRODUCT = "/product/ynnFQcGDLfaUcGhp/";
    private static final String PAGE = PRODUCT + "index.html";
    private static final String CATALOG = PRODUCT + "__fkg_localization__/catalog.json";
    private static final String FONT = PRODUCT + "__fkg_localization__/NotoSansSC.ttf";
    private static final String STORY_PACK_PREFIX = PRODUCT + "__fkg_localization__/stories/";
    private static final int MAX_SCRIPT_BYTES = 1024 * 1024;
    private static final Map<WebView, State> STATES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();

    private GameLocalization() {}

    public static void load(WebView view, String url) {
        State state = STATES.get(view);
        if (state == null) {
            state = new State();
            STATES.put(view, state);
        }
        int navigation = ++state.navigation;
        state.snapshot = null;
        install(view, state, null);
        if (!isGamePage(url)) {
            view.loadUrl(url);
            return;
        }
        State current = state;
        Context context = view.getContext().getApplicationContext();
        LOADER.execute(() -> {
            try {
                LocaleFiles.Snapshot snapshot = LocaleFiles.read(context);
                String script = snapshot == null ? null : LocaleFiles.readUtf8(
                        context.getAssets().open(LocaleFiles.ASSETS + "bootstrap.js"), MAX_SCRIPT_BYTES);
                MAIN.post(() -> {
                    if (navigation != current.navigation) return;
                    current.snapshot = snapshot;
                    current.reportedStoryFailure = false;
                    if (script != null) install(view, current, script);
                    view.loadUrl(url);
                });
            } catch (Exception error) {
                Log.w(TAG, "Failed to prepare game localization", error);
                MAIN.post(() -> {
                    if (navigation != current.navigation) return;
                    Toast.makeText(context, "无法读取外置词库，已加载日文原版。", Toast.LENGTH_LONG).show();
                    view.loadUrl(url);
                });
            }
        });
    }

    private static void install(WebView view, State state, String script) {
        state.fallback = script;
        try {
            if (state.handler != null) {
                state.handler.remove();
                state.handler = null;
            }
            if (script != null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                state.handler = WebViewCompat.addDocumentStartJavaScript(
                        view, script, Collections.singleton("https://" + HOST));
                state.fallback = null;
            }
        } catch (RuntimeException | LinkageError error) {
            Log.w(TAG, "Document-start injection unavailable", error);
        }
    }

    public static void pageFinished(WebView view, String url) {
        State state = STATES.get(view);
        if (state != null && state.fallback != null && isGamePage(url)) {
            view.evaluateJavascript(state.fallback, null);
        }
    }

    public static void destroy(WebView view) {
        State state = STATES.remove(view);
        if (state != null) ++state.navigation;
    }

    public static WebResourceResponse resource(WebView view, WebResourceRequest request) {
        State state = STATES.get(view);
        Uri url = request.getUrl();
        if (state == null || !isGameOrigin(url) || !"GET".equals(request.getMethod())) return null;
        String path = url.getEncodedPath();
        if (path == null) return null;
        LocaleFiles.Snapshot snapshot = state.snapshot;
        if (CATALOG.equals(path)) {
            Map<String, String> headers = Collections.singletonMap("Cache-Control", "no-store");
            if (snapshot == null) {
                return new WebResourceResponse("application/json", "UTF-8", 404, "Not Found",
                        headers, new ByteArrayInputStream(new byte[0]));
            }
            return new WebResourceResponse("application/json", "UTF-8", 200, "OK",
                    headers, new ByteArrayInputStream(snapshot.catalog));
        }
        if (snapshot == null) return null;
        if (FONT.equals(path)) {
            try {
                InputStream font = view.getContext().getAssets().open(LocaleFiles.ASSETS + "NotoSansSC.ttf");
                return new WebResourceResponse("font/ttf", null, font);
            } catch (java.io.IOException error) {
                Log.w(TAG, "Bundled font unavailable", error);
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                        Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
            }
        }
        if (path.startsWith(STORY_PACK_PREFIX)) {
            Map<String, String> headers = Collections.singletonMap("Cache-Control", "no-store");
            String pack = path.substring(STORY_PACK_PREFIX.length());
            if (!LocaleFiles.isSafeStoryPackPath(pack)) {
                return new WebResourceResponse("application/json", "UTF-8", 403, "Forbidden",
                        headers, new ByteArrayInputStream(new byte[0]));
            }
            Uri packUri = snapshot.storyPackUris.get(pack);
            if (packUri == null) {
                return new WebResourceResponse("application/json", "UTF-8", 404, "Not Found",
                        headers, new ByteArrayInputStream(new byte[0]));
            }
            try {
                InputStream stream = view.getContext().getContentResolver().openInputStream(packUri);
                if (stream == null) throw new FileNotFoundException(pack);
                return new WebResourceResponse("application/json", "UTF-8", 200, "OK",
                        headers, stream);
            } catch (Exception error) {
                Log.w(TAG, "Localized story pack unavailable: " + pack, error);
                MAIN.post(() -> {
                    if (state.snapshot != snapshot || state.reportedStoryFailure) return;
                    state.reportedStoryFailure = true;
                    Toast.makeText(view.getContext().getApplicationContext(),
                            "无法读取外置剧情分包，正在加载原版剧情。", Toast.LENGTH_LONG).show();
                });
                return new WebResourceResponse("application/json", "UTF-8", 500, "Internal Server Error",
                        headers, new ByteArrayInputStream(new byte[0]));
            }
        }
        return null;
    }

    private static boolean isGamePage(String url) {
        if (url == null) return false;
        Uri parsed = Uri.parse(url);
        return isGameOrigin(parsed) && PAGE.equals(parsed.getEncodedPath());
    }

    private static boolean isGameOrigin(Uri url) {
        return "https".equals(url.getScheme()) && HOST.equals(url.getHost())
                && (url.getPort() == -1 || url.getPort() == 443);
    }

    private static final class State {
        int navigation;
        ScriptHandler handler;
        String fallback;
        boolean reportedStoryFailure;
        volatile LocaleFiles.Snapshot snapshot;
    }
}
