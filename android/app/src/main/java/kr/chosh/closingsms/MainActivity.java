package kr.chosh.closingsms;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.View;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * 마감문자 앱 (설치형).
 * 화면은 깃허브 페이지의 마감문자 앱을 그대로 보여 주고,
 * 문자 보내기만 휴대폰에서 직접(원터치) 처리한다.
 */
public class MainActivity extends Activity {
    private static final String HOST = "chosh3844-art.github.io";
    private static final String BASE = "https://chosh3844-art.github.io/closing-sms-app/";
    private static final String ACTION_SENT = "kr.chosh.closingsms.SMS_SENT";
    private static final int REQ_FILE = 11;
    private static final int REQ_SMS = 12;
    private static final int REQ_RCV = 13;

    private WebView web;
    private volatile String currentUrl = "";
    private ValueCallback<Uri[]> fileCallback;

    // 문자 한 건(여러 조각일 수 있음)의 결과 모으기
    private final HashMap<String, int[]> pending = new HashMap<>(); // id -> {남은 조각 수, 실패 수, 마지막 오류코드}

    private final BroadcastReceiver sentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String id = intent.getStringExtra("id");
            if (id == null) return;
            int code = getResultCode();
            synchronized (pending) {
                int[] st = pending.get(id);
                if (st == null) return;
                st[0]--;
                if (code != Activity.RESULT_OK) { st[1]++; st[2] = code; }
                if (st[0] <= 0) {
                    pending.remove(id);
                    report(id, st[1] == 0, st[1] == 0 ? "" : errText(st[2]));
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 밝은 화면에 맞춰 위 상태 표시줄과 아래 단추 줄을 흰색으로
        try {
            getWindow().setStatusBarColor(Color.WHITE);
            int f = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) { getWindow().setNavigationBarColor(Color.WHITE); f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR; }
            getWindow().getDecorView().setSystemUiVisibility(f);
        } catch (Exception ignored) {}
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(248, 250, 252));
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString() + " ClosingSmsApp/1");

        web.addJavascriptInterface(new Bridge(), "AndroidSms");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                currentUrl = url;
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                currentUrl = url;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return handleUrl(req.getUrl());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(pick, "휴대폰 발송 파일 고르기"), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        IntentFilter f = new IntentFilter(ACTION_SENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(sentReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(sentReceiver, f);

        web.loadUrl(urlFromIntent(getIntent()));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String u = urlFromIntent(intent);
        if (intent.getData() != null) web.loadUrl(u);
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(sentReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // 뒤로 가기는 앱 화면이 처리: 첫 화면으로 돌아가고, 첫 화면에서는 [앱을 닫을까요?]를 띄움
        web.evaluateJavascript("(function(){try{return window.appBack?appBack():'no'}catch(e){return 'no'}})()", v -> {
            if (v == null || v.contains("no")) { if (web.canGoBack()) web.goBack(); else finish(); }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            Uri[] res = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                    res = new Uri[]{data.getClipData().getItemAt(0).getUri()};
                } else if (data.getData() != null) {
                    res = new Uri[]{data.getData()};
                }
            }
            if (fileCallback != null) fileCallback.onReceiveValue(res);
            fileCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_SMS) {
            boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            js("window.__smsPerm && window.__smsPerm(" + ok + ")");
        }
        if (requestCode == REQ_RCV) {
            boolean ok = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            js("window.__replyPerm && window.__replyPerm(" + ok + ")");
        }
    }

    // 메일 링크(https 또는 closingsms://)로 열렸으면 그 주소를, 아니면 첫 화면을 연다
    private String urlFromIntent(Intent intent) {
        Uri d = intent == null ? null : intent.getData();
        if (d == null) return BASE;
        if ("https".equals(d.getScheme()) && HOST.equals(d.getHost())) return d.toString();
        if ("closingsms".equals(d.getScheme())) {
            String frag = d.getEncodedFragment();
            String q = d.getEncodedQuery();
            if (frag != null && !frag.isEmpty()) return BASE + "#" + frag;
            if (q != null && !q.isEmpty()) return BASE + "#" + q;
        }
        return BASE;
    }

    // 우리 페이지는 앱 안에서, 문자·카톡 같은 다른 주소는 해당 앱으로
    private boolean handleUrl(Uri u) {
        String sch = u.getScheme() == null ? "" : u.getScheme();
        if (("https".equals(sch) || "http".equals(sch))) {
            if (HOST.equals(u.getHost()) && u.getPath() != null && u.getPath().startsWith("/closing-sms-app")) return false;
            openExternal(new Intent(Intent.ACTION_VIEW, u));
            return true;
        }
        try {
            Intent it;
            if ("intent".equals(sch)) {
                it = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME);
                it.addCategory(Intent.CATEGORY_BROWSABLE);
                it.setComponent(null);
                it.setSelector(null);
            } else {
                it = new Intent(Intent.ACTION_VIEW, u);
            }
            openExternal(it);
        } catch (Exception e) {
            toast("열 수 있는 앱이 없습니다.");
        }
        return true;
    }

    private void openExternal(Intent it) {
        try {
            startActivity(it);
        } catch (Exception e) {
            toast("열 수 있는 앱이 없습니다.");
        }
    }

    private boolean fromOurPage() {
        try {
            Uri u = Uri.parse(currentUrl);
            return "https".equals(u.getScheme()) && HOST.equals(u.getHost());
        } catch (Exception e) {
            return false;
        }
    }

    private void report(String id, boolean ok, String why) {
        js("window.__smsResult && window.__smsResult(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(why) + ")");
    }

    private void js(final String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    private void toast(final String t) {
        runOnUiThread(() -> Toast.makeText(MainActivity.this, t, Toast.LENGTH_SHORT).show());
    }

    private static String errText(int code) {
        switch (code) {
            case SmsManager.RESULT_ERROR_NO_SERVICE: return "통신 신호 없음";
            case SmsManager.RESULT_ERROR_RADIO_OFF: return "비행기 모드 또는 통신 꺼짐";
            case SmsManager.RESULT_ERROR_NULL_PDU: return "문자 만들기 오류";
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE: return "통신사 발송 실패";
            default: return "발송 실패 (코드 " + code + ")";
        }
    }

    /** 웹 화면에서 부르는 기능 */
    public class Bridge {
        @JavascriptInterface
        public boolean available() {
            return true;
        }

        @JavascriptInterface
        public boolean hasPermission() {
            return checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED;
        }

        /** 회신 확인: 받은 문자 읽기 권한 */
        @JavascriptInterface
        public boolean hasReplyPermission() {
            return checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED;
        }

        @JavascriptInterface
        public void requestReplyPermission() {
            runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS}, REQ_RCV));
        }

        /** 앱이 받아 둔 문자 목록 (번호·내용·시각). 우리 화면에서만 */
        @JavascriptInterface
        public String getReplies() {
            if (!fromOurPage()) return "[]";
            return SmsReplyReceiver.all(MainActivity.this);
        }

        @JavascriptInterface
        public void requestPermission() {
            runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.SEND_SMS}, REQ_SMS));
        }

        /** 문자 1건 보내기. 결과는 window.__smsResult(id, ok, why) 로 알려 준다. 바로 돌려주는 값: "ok" | "perm" | "deny" | 오류 */
        @JavascriptInterface
        public String send(String id, String phone, String text) {
            if (!fromOurPage()) return "deny";
            if (!hasPermission()) {
                requestPermission();
                return "perm";
            }
            String num = phone == null ? "" : phone.replaceAll("[^0-9+]", "");
            if (num.length() < 8 || text == null || text.isEmpty()) return "번호 또는 내용 없음";
            try {
                SmsManager sm = Build.VERSION.SDK_INT >= 31 ? getSystemService(SmsManager.class) : SmsManager.getDefault();
                ArrayList<String> parts = sm.divideMessage(text);
                ArrayList<PendingIntent> sent = new ArrayList<>();
                for (int i = 0; i < parts.size(); i++) {
                    Intent it = new Intent(ACTION_SENT).setPackage(getPackageName()).putExtra("id", id);
                    sent.add(PendingIntent.getBroadcast(MainActivity.this, (id + "#" + i).hashCode(), it,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                }
                synchronized (pending) {
                    pending.put(id, new int[]{parts.size(), 0, 0});
                }
                if (parts.size() > 1) sm.sendMultipartTextMessage(num, null, parts, sent, null);
                else sm.sendTextMessage(num, null, text, sent.get(0), null);
                return "ok";
            } catch (Exception e) {
                synchronized (pending) { pending.remove(id); }
                return "오류: " + e.getMessage();
            }
        }

        /** 앱 종료 확인 창에서 [닫기]를 누르면 앱을 닫음 */
        // 발송 취소 뒤: 그 거래처 문자 화면 열기
        @JavascriptInterface
        public void openSms(String phone) {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + phone))); }
                catch (Exception e) { toast("문자 앱을 열지 못했습니다."); }
            });
        }

        @JavascriptInterface
        public void exitApp() {
            runOnUiThread(() -> finishAndRemoveTask());
        }

        /** 카카오톡 공유 창 바로 열기 */
        @JavascriptInterface
        public void shareKakao(String text) {
            runOnUiThread(() -> {
                Intent it = new Intent(Intent.ACTION_SEND);
                it.setType("text/plain");
                it.putExtra(Intent.EXTRA_TEXT, text);
                it.setPackage("com.kakao.talk");
                try {
                    startActivity(it);
                } catch (Exception e) {
                    it.setPackage(null);
                    try { startActivity(Intent.createChooser(it, "보낼 앱 고르기")); } catch (Exception ignored) {}
                }
            });
        }
    }
}
