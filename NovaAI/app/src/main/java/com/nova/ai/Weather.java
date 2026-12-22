package com.nova.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * v3.2 weather via Open-Meteo (free, no API key).
 * City search: geocoding-api.open-meteo.com; forecast: api.open-meteo.com.
 */
public class Weather {

    public static class Place {
        public String name;
        public double lat, lon;
        public Place(String name, double lat, double lon) {
            this.name = name; this.lat = lat; this.lon = lon;
        }
    }

    public static Place dhaka() { return new Place("ঢাকা (Dhaka)", 23.8103, 90.4125); }

    public static Place searchCity(String city) throws Exception {
        String url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&name="
                + URLEncoder.encode(city, "UTF-8");
        JSONObject res = new JSONObject(get(url));
        JSONArray arr = res.optJSONArray("results");
        if (arr == null || arr.length() == 0) return null;
        JSONObject o = arr.getJSONObject(0);
        String name = o.optString("name", city);
        String country = o.optString("country", "");
        if (!country.isEmpty()) name += ", " + country;
        double lat = o.optDouble("latitude", Double.NaN);
        double lon = o.optDouble("longitude", Double.NaN);
        if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) return null;
        return new Place(name, lat, lon);
    }

    public static String forecastText(Place p) throws Exception {
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + p.lat
                + "&longitude=" + p.lon
                + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_2m"
                + "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&timezone=auto&forecast_days=1";
        JSONObject res = new JSONObject(get(url));
        JSONObject cur = res.getJSONObject("current");
        JSONObject daily = res.optJSONObject("daily");
        double temp = cur.optDouble("temperature_2m");
        double feels = cur.optDouble("apparent_temperature");
        int hum = cur.optInt("relative_humidity_2m");
        double wind = cur.optDouble("wind_speed_2m");
        int code = cur.optInt("weather_code");
        StringBuilder sb = new StringBuilder();
        sb.append("🌦 ").append(p.name).append("-এর আবহাওয়া\n");
        sb.append(describe(code)).append("\n");
        sb.append("🌡 এখন ").append(Math.round(temp)).append("°C")
          .append(" (অনুভূতি ").append(Math.round(feels)).append("°C)\n");
        sb.append("💧 আর্দ্রতা ").append(hum).append("%   🌬 বাতাস ")
          .append(Math.round(wind)).append(" km/h");
        if (daily != null) {
            JSONArray max = daily.optJSONArray("temperature_2m_max");
            JSONArray min = daily.optJSONArray("temperature_2m_min");
            JSONArray rain = daily.optJSONArray("precipitation_probability_max");
            if (max != null && max.length() > 0 && min != null && min.length() > 0) {
                sb.append("\n📈 আজ সর্বোচ্চ ").append(Math.round(max.optDouble(0)))
                  .append("°C, সর্বনিম্ন ").append(Math.round(min.optDouble(0))).append("°C");
            }
            if (rain != null && rain.length() > 0 && !rain.isNull(0)) {
                sb.append("\n☔ বৃষ্টির সম্ভাবনা ").append(rain.optInt(0)).append("%");
            }
        }
        return sb.toString();
    }

    private static String describe(int code) {
        if (code == 0) return "☀️ পরিষ্কার আকাশ";
        if (code == 1 || code == 2) return "🌤 হালকা মেঘ";
        if (code == 3) return "☁️ মেঘলা আকাশ";
        if (code == 45 || code == 48) return "🌫 কুয়াশা";
        if (code >= 51 && code <= 57) return "🌦 গুঁড়ি গুঁড়ি বৃষ্টি";
        if (code >= 61 && code <= 67) return "🌧 বৃষ্টি হচ্ছে";
        if (code >= 71 && code <= 77) return "❄️ তুষার";
        if (code >= 80 && code <= 82) return "🌧 ঝোড়ো বৃষ্টি";
        if (code >= 95) return "⛈ বজ্রঝড়";
        return "🌦 আবহাওয়া";
    }

    private static String get(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) throw new Exception("weather HTTP " + code);
        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192]; int n;
        while ((n = br.read(buf)) > 0) {
            sb.append(buf, 0, n);
            if (sb.length() > 500000) { br.close(); throw new Exception("weather response too large"); }
        }
        br.close();
        conn.disconnect();
        return sb.toString();
    }
}
