package ir.mza.mzor;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Looper;
import android.os.Message;
import android.provider.Settings;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;

import ir.myket.billingclient.IabHelper;

public class MainActivity extends AppCompatActivity {

    private static final String SITE_URL = "https://mzaai.ir/";
    private static final String APP_VERSION = "1.5.5";
    private static final String[] PLAN_SKUS = {
            "pup_plan", "wolf_plan", "alpha_plan",
            "pup_12m", "wolf_12m", "alpha_12m"
    };
    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int REQ_WEB_PERMISSIONS = 2001;
    private static final int REQ_MIC_ON_START = 2002;
    private static final int REQ_LOCATION = 2003;
    private static final String[] BANK_HOSTS = {
            "zarinpal.com", "zibal.ir", "idpay.ir", "nextpay.org", "nextpay.ir",
            "shaparak.ir", "pay.ir", "payping.ir", "vandar.io", "aqayepardakht.ir",
            "behpardakht.com", "sadadpsp.ir", "sep.ir", "pec.ir", "gateway.zibal.ir"
    };

    private WebView webView;
    private ProgressBar progressBar;
    private View offlineView;
    private ValueCallback<Uri[]> filePathCallback;
    private PermissionRequest pendingWebPermissionRequest;
    private GeolocationPermissions.Callback pendingGeoCallback;
    private String pendingGeoOrigin;
    private boolean locationRequestOpen;
    private boolean pageLoaded;
    private IabHelper billingHelper;
    private boolean billingReady;
    private boolean purchaseInFlight;
    private String pendingSku;
    private String billingError;
    private ir.myket.billingclient.util.Purchase pendingConsume;
    private ConnectivityManager.NetworkCallback networkCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 2004);
        }
        setContentView(R.layout.activity_main);
        webView = findViewById(R.id.webview);
        progressBar = findViewById(R.id.progress);
        offlineView = findViewById(R.id.offline);
        findViewById(R.id.offlineRetry).setOnClickListener(v -> retryLoad());

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);
        cookies.flush();

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setGeolocationEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setAllowFileAccess(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        webView.clearCache(true);

        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_AUTO);
        }

        webView.addJavascriptInterface(new AppBridge(), "MzaAndroid");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(view, request.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                pageLoaded = true;
                hideOffline();
                view.evaluateJavascript(pageHook(), null);
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request == null || !request.isForMainFrame()) return;
                showOffline();
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
                progressBar.setProgress(newProgress);
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                WebView popup = new WebView(MainActivity.this);
                popup.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView popupView, WebResourceRequest request) {
                        handleUrl(webView, request.getUrl());
                        return true;
                    }
                });
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE_CHOOSER);
                } catch (ActivityNotFoundException e) {
                    filePathCallback.onReceiveValue(null);
                    filePathCallback = null;
                    return false;
                }
                return true;
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> handleWebPermission(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (request == pendingWebPermissionRequest) pendingWebPermissionRequest = null;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                runOnUiThread(() -> {
                    pendingGeoCallback = callback;
                    pendingGeoOrigin = origin;
                    requestLocationFromApp();
                });
            }
        });

        setupBilling();
        watchNetwork();
        if (!hasInternet()) {
            showOffline();
            return;
        }
        if (hasMicPermission()) webView.loadUrl(SITE_URL + "?app=" + APP_VERSION);
        else ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC_ON_START);
    }

    private String pageHook() {
        return "(function(){"
                + "window.MzaAndroidApp=true;"
                + "document.querySelectorAll('a[target]').forEach(function(a){a.removeAttribute('target');});"
                + "window.open=function(u){if(u)location.href=u;return null;};"
                + "function sku(plan,days){plan=String(plan||'');days=Number(days)||30;"
                + "if(plan!=='pup'&&plan!=='wolf'&&plan!=='alpha')return '';"
                + "return days>=180?plan+'_12m':plan+'_plan';}"
                + "function fixHomeLinks(){"
                + "document.querySelectorAll('a').forEach(function(a){"
                + "var h=(a.getAttribute('href')||'')+ ' ' +(a.getAttribute('title')||'')+ ' ' +(a.getAttribute('alt')||'');"
                + "h=h.toLowerCase();"
                + "if(h.indexOf('cafebazaar')>=0||h.indexOf('بازار')>=0){a.remove();return;}"
                + "var id='';"
                + "if(h.indexOf('digikala')>=0)id='com.digikala';"
                + "else if(h.indexOf('aparat')>=0)id='com.aparat';"
                + "else if(h.indexOf('filimo')>=0)id='com.sabaidea.filimo';"
                + "else if(h.indexOf('snapp')>=0)id='cab.snapp.passenger';"
                + "else if(h.indexOf('divar')>=0)id='ir.divar';"
                + "else if(h.indexOf('torob')>=0)id='ir.torob';"
                + "else if(h.indexOf('namava')>=0)id='com.namava.tv';"
                + "if(id){a.setAttribute('href','myket://details?id='+id);a.removeAttribute('target');}"
                + "});}"
                + "fixHomeLinks();new MutationObserver(fixHomeLinks).observe(document.documentElement,{childList:true,subtree:true});"
                + "if(typeof startPayment==='function'&&!startPayment.__mza){"
                + "var orig=startPayment;"
                + "startPayment=function(pid,days,btn){var s=sku(pid,days);"
                + "if(window.MzaAndroid&&s){window.MzaAndroid.purchase(s);return;}return orig(pid,days,btn);};"
                + "startPayment.__mza=true;}"
                + "})();";
    }

    private void setupBilling() {
        billingHelper = new IabHelper(this, getString(R.string.myket_public_key));
        billingHelper.startSetup(result -> runOnUiThread(() -> {
            billingReady = result.isSuccess();
            billingError = result.isSuccess() ? null : result.getMessage();
            if (billingReady) recoverOwnedPurchases();
            if (billingReady && pendingSku != null) {
                String sku = pendingSku;
                pendingSku = null;
                launchPurchase(sku);
            }
        }));
    }

    private void recoverOwnedPurchases() {
        if (billingHelper == null) return;
        try {
            billingHelper.queryInventoryAsync(false, java.util.Arrays.asList(PLAN_SKUS), (result, inventory) -> runOnUiThread(() -> {
                if (!result.isSuccess() || inventory == null) return;
                for (String sku : PLAN_SKUS) {
                    ir.myket.billingclient.util.Purchase owned = inventory.getPurchase(sku);
                    if (owned != null) notifyPurchase(owned);
                }
            }));
        } catch (Exception ignored) {}
    }

    private boolean handleUrl(WebView view, Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if ("myket".equalsIgnoreCase(scheme)) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                intent.setPackage("ir.mservices.market");
                startActivity(intent);
            } catch (Exception e) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
            }
            return true;
        }
        if (isBankGateway(uri)) {
            String sku = skuFrom(uri);
            if (sku == null) sku = pendingSku;
            if (sku == null) Toast.makeText(this, R.string.payment_myket_only, Toast.LENGTH_LONG).show();
            else startMyketPurchase(sku);
            return true;
        }
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            String host = uri.getHost();
            if (host != null && host.toLowerCase().contains("cafebazaar")) return true;
            String myketId = myketIdFor(host);
            if (myketId != null) {
                openMyket(myketId);
                return true;
            }
            if (view != null) view.loadUrl(uri.toString());
            return true;
        }
        return true;
    }

    private String myketIdFor(String host) {
        if (host == null) return null;
        host = host.toLowerCase();
        if (host.contains("cafebazaar")) return null;
        if (host.contains("digikala")) return "com.digikala";
        if (host.contains("aparat")) return "com.aparat";
        if (host.contains("filimo")) return "com.sabaidea.filimo";
        if (host.contains("snapp")) return "cab.snapp.passenger";
        if (host.contains("divar")) return "ir.divar";
        if (host.contains("torob")) return "ir.torob";
        if (host.contains("namava")) return "com.namava.tv";
        return null;
    }

    private void openMyket(String packageId) {
        Uri uri = Uri.parse("myket://details?id=" + packageId);
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.setPackage("ir.mservices.market");
            startActivity(intent);
        } catch (Exception e) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Exception ignored) {}
        }
    }

    private boolean isBankGateway(Uri uri) {
        String host = uri.getHost();
        if (host == null) return false;
        host = host.toLowerCase();
        if (host.contains("shaparak") || host.contains("zibal")) return true;
        for (String blocked : BANK_HOSTS) {
            if (host.equals(blocked) || host.endsWith("." + blocked)) return true;
        }
        return false;
    }

    private String skuFrom(Uri uri) {
        String raw = uri.toString();
        for (String sku : PLAN_SKUS) if (raw.contains(sku)) return sku;
        String[] params = {"sku", "productId", "plan", "plan_id"};
        for (String param : params) {
            String value = uri.getQueryParameter(param);
            if (isKnownSku(value)) return value.trim();
        }
        return null;
    }

    private boolean isKnownSku(String sku) {
        if (sku == null) return false;
        for (String known : PLAN_SKUS) if (known.equals(sku.trim())) return true;
        return false;
    }

    private void startMyketPurchase(String sku) {
        if (!isKnownSku(sku)) {
            Toast.makeText(this, R.string.payment_myket_only, Toast.LENGTH_LONG).show();
            return;
        }
        if (!isMyketInstalled()) {
            Toast.makeText(this, R.string.payment_myket_missing, Toast.LENGTH_LONG).show();
            return;
        }
        if (!billingReady || billingHelper == null) {
            pendingSku = sku;
            Toast.makeText(this, billingError == null ? getString(R.string.payment_myket_only) : billingError, Toast.LENGTH_LONG).show();
            return;
        }
        launchPurchase(sku);
    }

    private void launchPurchase(String sku) {
        if (purchaseInFlight || billingHelper == null) return;
        purchaseInFlight = true;
        try {
            billingHelper.launchPurchaseFlow(this, sku, (result, info) -> runOnUiThread(() -> {
                purchaseInFlight = false;
                if (result.isSuccess() && info != null) {
                    notifyPurchase(info);
                    return;
                }
                int code = result.getResponse();
                if (code == IabHelper.BILLING_RESPONSE_RESULT_ITEM_ALREADY_OWNED || code == 7) {
                    recoverOwnedPurchases();
                    return;
                }
                if (code == IabHelper.IABHELPER_USER_CANCELLED || code == 1) return;
                notifySite(false, sku, "", "", "", "");
                String message = result.getMessage();
                if (message != null && !message.toLowerCase().contains("cancel")) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                }
            }), "");
        } catch (Exception e) {
            purchaseInFlight = false;
            Toast.makeText(this, R.string.payment_myket_only, Toast.LENGTH_LONG).show();
        }
    }

    private void notifyPurchase(ir.myket.billingclient.util.Purchase info) {
        if (info == null) return;
        pendingConsume = info;
        notifySite(true, info.getSku(), info.getToken(), info.getOrderId(), info.getOriginalJson(), info.getSignature());
    }

    private void consumePending() {
        if (billingHelper == null || pendingConsume == null) return;
        final ir.myket.billingclient.util.Purchase item = pendingConsume;
        pendingConsume = null;
        try {
            billingHelper.consumeAsync(item, (purchase, result) -> {});
        } catch (Exception ignored) {}
    }

    private void notifySite(boolean success, String sku, String token, String orderId, String signedData, String signature) {
        if (webView == null) return;
        String json = "{\"success\":" + success
                + ",\"sku\":" + jsonString(sku)
                + ",\"token\":" + jsonString(token)
                + ",\"orderId\":" + jsonString(orderId)
                + ",\"signedData\":" + jsonString(signedData)
                + ",\"signature\":" + jsonString(signature) + "}";
        webView.evaluateJavascript("window.dispatchEvent(new CustomEvent('mza-myket-purchase',{detail:" + json + "}));", null);
    }

    private String jsonString(String value) {
        if (value == null) return "\"\"";
        String escaped = value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
        return "\"" + escaped + "\"";
    }

    private void notifyLocation(boolean granted, Double lat, Double lng) {
        if (webView == null) return;
        String latText = lat == null ? "null" : String.valueOf(lat);
        String lngText = lng == null ? "null" : String.valueOf(lng);
        webView.evaluateJavascript("window.dispatchEvent(new CustomEvent('mza-location',{detail:{granted:"
                + granted + ",lat:" + latText + ",lng:" + lngText + "}}));", null);
    }

    private String jsQuote(String value) {
        if (value == null) return "";
        return value.replace("\\", "").replace("'", "").replace("\n", "").replace("\r", "");
    }

    private boolean isMyketInstalled() {
        try {
            getPackageManager().getPackageInfo("ir.mservices.market", 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void handleWebPermission(PermissionRequest request) {
        boolean wantsAudio = false;
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) { wantsAudio = true; break; }
        }
        if (!wantsAudio) { request.deny(); return; }
        if (hasMicPermission()) { request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE}); return; }
        pendingWebPermissionRequest = request;
        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQ_WEB_PERMISSIONS);
    }

    private boolean hasMicPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasFineLocation() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasLocationPermission() {
        return hasFineLocation()
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean anyGranted(int[] grantResults) {
        for (int result : grantResults) if (result == PackageManager.PERMISSION_GRANTED) return true;
        return false;
    }

    private void finishGeo(boolean granted, Double lat, Double lng) {
        if (pendingGeoCallback != null && pendingGeoOrigin != null) {
            pendingGeoCallback.invoke(pendingGeoOrigin, granted, true);
        }
        pendingGeoCallback = null;
        pendingGeoOrigin = null;
        locationRequestOpen = false;
        notifyLocation(granted, lat, lng);
    }

    private void requestLocationFromApp() {
        if (hasLocationPermission()) {
            deliverNativeLocation();
            return;
        }
        SharedPreferences prefs = getSharedPreferences("mza", MODE_PRIVATE);
        boolean asked = prefs.getBoolean("loc_asked", false);
        boolean blocked = asked
                && !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.ACCESS_FINE_LOCATION)
                && !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.ACCESS_COARSE_LOCATION);
        if (blocked) {
            locationRequestOpen = false;
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            startActivity(intent);
            Toast.makeText(this, R.string.location_settings, Toast.LENGTH_LONG).show();
            return;
        }
        if (locationRequestOpen) return;
        locationRequestOpen = true;
        prefs.edit().putBoolean("loc_asked", true).apply();
        ActivityCompat.requestPermissions(this, new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        }, REQ_LOCATION);
    }

    @SuppressLint("MissingPermission")
    private void deliverNativeLocation() {
        LocationManager manager = (LocationManager) getSystemService(LOCATION_SERVICE);
        Location best = null;
        if (manager != null) {
            for (String provider : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                try {
                    Location found = manager.getLastKnownLocation(provider);
                    if (found != null && (best == null || found.getTime() > best.getTime())) best = found;
                } catch (Exception ignored) {}
            }
        }
        if (best != null) {
            finishGeo(true, best.getLatitude(), best.getLongitude());
            return;
        }
        if (manager == null) {
            finishGeo(true, null, null);
            return;
        }
        String provider = hasFineLocation() && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
        try {
            manager.requestSingleUpdate(provider, new LocationListener() {
                @Override public void onLocationChanged(@NonNull Location location) {
                    finishGeo(true, location.getLatitude(), location.getLongitude());
                }
                @Override public void onProviderDisabled(@NonNull String provider) {}
                @Override public void onProviderEnabled(@NonNull String provider) {}
                @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            }, Looper.getMainLooper());
        } catch (Exception e) {
            finishGeo(true, null, null);
        }
    }

    private boolean hasInternet() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return true;
        Network network = cm.getActiveNetwork();
        if (network == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private void showOffline() {
        if (offlineView != null) offlineView.setVisibility(View.VISIBLE);
        if (webView != null) webView.setVisibility(View.GONE);
        if (progressBar != null) progressBar.setVisibility(View.GONE);
    }

    private void hideOffline() {
        if (offlineView != null) offlineView.setVisibility(View.GONE);
        if (webView != null) webView.setVisibility(View.VISIBLE);
    }

    private void retryLoad() {
        if (!hasInternet()) {
            Toast.makeText(this, R.string.offline_title, Toast.LENGTH_SHORT).show();
            return;
        }
        hideOffline();
        if (!pageLoaded) webView.loadUrl(SITE_URL + "?app=" + APP_VERSION);
        else webView.reload();
    }

    private void watchNetwork() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                runOnUiThread(() -> {
                    if (offlineView != null && offlineView.getVisibility() == View.VISIBLE) retryLoad();
                });
            }
        };
        cm.registerDefaultNetworkCallback(networkCallback);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = anyGranted(grantResults);
        if (requestCode == REQ_MIC_ON_START) {
            if (!granted) Toast.makeText(this, R.string.mic_denied, Toast.LENGTH_LONG).show();
            webView.loadUrl(SITE_URL + "?app=" + APP_VERSION);
            return;
        }
        if (requestCode == REQ_WEB_PERMISSIONS && pendingWebPermissionRequest != null) {
            if (granted) pendingWebPermissionRequest.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            else {
                pendingWebPermissionRequest.deny();
                Toast.makeText(this, R.string.mic_denied, Toast.LENGTH_LONG).show();
            }
            pendingWebPermissionRequest = null;
            return;
        }
        if (requestCode == REQ_LOCATION) {
            locationRequestOpen = false;
            if (!granted) {
                Toast.makeText(this, R.string.location_denied, Toast.LENGTH_LONG).show();
                finishGeo(false, null, null);
                return;
            }
            deliverNativeLocation();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE_CHOOSER) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int i = 0; i < count; i++) results[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) results = new Uri[]{data.getData()};
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onStop() {
        CookieManager.getInstance().flush();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        CookieManager.getInstance().flush();
        if (networkCallback != null) {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null) cm.unregisterNetworkCallback(networkCallback);
        }
        if (billingHelper != null) { billingHelper.dispose(); billingHelper = null; }
        super.onDestroy();
    }

    private class AppBridge {
        @JavascriptInterface
        public void flushCookies() {
            CookieManager.getInstance().flush();
        }

        @JavascriptInterface
        public void purchase(String sku) {
            if (!isKnownSku(sku)) return;
            final String product = sku.trim();
            runOnUiThread(() -> startMyketPurchase(product));
        }

        @JavascriptInterface
        public void consumeLast() {
            runOnUiThread(() -> consumePending());
        }

        @JavascriptInterface
        public void requestLocation() {
            runOnUiThread(() -> requestLocationFromApp());
        }

        @JavascriptInterface
        public void scheduleReminder(String id, String title, String whenMs, String repeat) {
            try {
                long when = Long.parseLong(whenMs);
                int req = Math.abs(id.hashCode());
                Intent intent = new Intent(MainActivity.this, ReminderReceiver.class);
                intent.putExtra("title", title);
                intent.putExtra("id", id);
                intent.putExtra("repeat", repeat == null ? "" : repeat);
                PendingIntent pi = PendingIntent.getBroadcast(MainActivity.this, req, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
                if (am == null) return;
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
                } else {
                    am.setExact(AlarmManager.RTC_WAKEUP, when, pi);
                }
            } catch (Exception ignored) {}
        }
    }
}
