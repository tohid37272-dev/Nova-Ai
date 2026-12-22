package com.nova.ai;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** v3.3 expense tracker. Local only (Store.EXPENSES). */
public class Expenses {

    public static String bnToEn(String t) {
        String bn = "০১২৩৪৫৬৭৮৯";
        StringBuilder sb = new StringBuilder();
        for (char c : t.toCharArray()) {
            int i = bn.indexOf(c);
            sb.append(i >= 0 ? (char) ('0' + i) : c);
        }
        return sb.toString();
    }

    /** Parse "খরচ ৫০০ বাজার" / "আজ ২০০ টাকা খরচ" / "expense 300 food". Returns item or null. */
    public static JSONObject parseAndAdd(Context ctx, String raw) {
        String en = bnToEn(raw);
        Matcher m = Pattern.compile("(\\d{1,9}(?:\\.\\d{1,2})?)").matcher(en);
        if (!m.find()) return null;
        double amount;
        try { amount = Double.parseDouble(m.group(1)); } catch (Exception e) { return null; }
        if (amount <= 0 || amount > 100000000 || Double.isNaN(amount) || Double.isInfinite(amount)) return null;
        String cat = en.substring(0, m.start()) + " " + en.substring(m.end())
                .replace("খরচ", " ").replace("টাকা", " ").replace("আজ", " ")
                .replace("expense", " ").replace("spent", " ").replace("taka", " ")
                .replaceAll("\\s+", " ").trim();
        if (cat.isEmpty()) cat = "অন্যান্য";
        if (cat.length() > 40) cat = cat.substring(0, 40);
        JSONArray arr = Store.list(ctx, Store.EXPENSES);
        JSONObject o = new JSONObject();
        try {
            o.put("id", Store.newId());
            o.put("amount", amount);
            o.put("category", cat);
            o.put("ts", System.currentTimeMillis());
        } catch (Exception ignored) { }
        arr.put(o);
        Store.save(ctx, Store.EXPENSES, arr);
        return o;
    }

    public static String summary(Context ctx) {
        JSONArray arr = Store.list(ctx, Store.EXPENSES);
        Calendar now = Calendar.getInstance();
        double today = 0, month = 0;
        Map<String, Double> byCat = new LinkedHashMap<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(o.optLong("ts"));
            double amt = o.optDouble("amount");
            if (c.get(Calendar.YEAR) == now.get(Calendar.YEAR)
                    && c.get(Calendar.MONTH) == now.get(Calendar.MONTH)) {
                month += amt;
                String cat = o.optString("category", "অন্যান্য");
                Double prev = byCat.get(cat);
                byCat.put(cat, (prev == null ? 0 : prev) + amt);
                if (c.get(Calendar.DAY_OF_MONTH) == now.get(Calendar.DAY_OF_MONTH)) today += amt;
            }
        }
        StringBuilder sb = new StringBuilder("💰 খরচের হিসাব\nআজ: " + fmt(today)
                + " টাকা\nএই মাসে মোট: " + fmt(month) + " টাকা");
        if (!byCat.isEmpty()) {
            sb.append("\n\nখাত অনুযায়ী (এই মাস):");
            for (Map.Entry<String, Double> e : byCat.entrySet()) {
                sb.append("\n• ").append(e.getKey()).append(": ").append(fmt(e.getValue())).append(" টাকা");
            }
        }
        if (arr.length() == 0) sb.append("\n\nএখনো কোনো খরচ লেখা নেই। বলো: খরচ ৫০০ বাজার");
        return sb.toString();
    }

    public static String fmt(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0";
        if (v == Math.floor(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        return String.format(java.util.Locale.US, "%.2f", v);
    }
}
