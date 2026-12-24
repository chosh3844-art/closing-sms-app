package kr.chosh.closingsms;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import org.json.JSONArray;
import org.json.JSONObject;

/** 받은 문자를 앱 안에만 잠시 모아 둔다. 거래처인지 고르는 일은 앱 화면이 한다. */
public class SmsReplyReceiver extends BroadcastReceiver {
    static final String PREF = "replies";
    static final int MAX = 300;

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        try {
            SmsMessage[] msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent);
            if (msgs == null || msgs.length == 0) return;
            String from = msgs[0].getOriginatingAddress();
            StringBuilder body = new StringBuilder();
            for (SmsMessage m : msgs) if (m != null && m.getMessageBody() != null) body.append(m.getMessageBody());
            long t = msgs[0].getTimestampMillis();
            if (t <= 0) t = System.currentTimeMillis();
            add(ctx, from == null ? "" : from, body.toString(), t);
        } catch (Exception ignored) {}
    }

    static synchronized void add(Context ctx, String from, String body, long t) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            JSONArray a = new JSONArray(sp.getString("list", "[]"));
            JSONObject o = new JSONObject();
            o.put("p", from.replaceAll("[^0-9]", ""));
            o.put("b", body.length() > 500 ? body.substring(0, 500) : body);
            o.put("t", t);
            a.put(o);
            JSONArray keep = new JSONArray();
            for (int i = Math.max(0, a.length() - MAX); i < a.length(); i++) keep.put(a.get(i));
            sp.edit().putString("list", keep.toString()).apply();
        } catch (Exception ignored) {}
    }

    static String all(Context ctx) {
        return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("list", "[]");
    }
}
