package com.nova.ai;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;

/** v3.3 English learning: built-in word list, daily word, quiz, progress. */
public class EnglishLearn {

    // word | Bengali meaning | example
    public static final String[][] WORDS = {
        {"Brave","সাহসী","He is brave enough to try."},
        {"Honest","সৎ","Always be honest with people."},
        {"Patient","ধৈর্যশীল","Be patient, success takes time."},
        {"Clever","চালাক / বুদ্ধিমান","She is a clever student."},
        {"Journey","ভ্রমণ / যাত্রা","Life is a long journey."},
        {"Success","সাফল্য","Hard work brings success."},
        {"Failure","ব্যর্থতা","Failure teaches us lessons."},
        {"Dream","স্বপ্ন","Never stop chasing your dream."},
        {"Future","ভবিষ্যৎ","Your future is in your hands."},
        {"Memory","স্মৃতি","This photo is a sweet memory."},
        {"Village","গ্রাম","I live in a small village."},
        {"Market","বাজার","The market is very busy today."},
        {"Friend","বন্ধু","A true friend helps in trouble."},
        {"Family","পরিবার","Family comes first."},
        {"Teacher","শিক্ষক","My teacher is very kind."},
        {"Student","ছাত্র","Every student can learn."},
        {"Book","বই","Reading books makes us wise."},
        {"Story","গল্প","Tell me a story."},
        {"Video","ভিডিও","I upload videos every day."},
        {"Channel","চ্যানেল","My channel is growing slowly."},
        {"Money","টাকা","Money cannot buy happiness."},
        {"Time","সময়","Time is very valuable."},
        {"Work","কাজ","Work hard and stay humble."},
        {"Love","ভালোবাসা","Love your parents."},
        {"Hope","আশা","Hope keeps us alive."},
        {"Fear","ভয়","Do not fear failure."},
        {"Strong","শক্তিশালী","Stay strong in hard times."},
        {"Weak","দুর্বল","Everyone feels weak sometimes."},
        {"Happy","খুশি","Be happy with what you have."},
        {"Sad","দুঃখী","Why are you sad today?"},
        {"Angry","রাগী","Do not get angry quickly."},
        {"Kind","দয়ালু","Be kind to everyone."},
        {"Polite","ভদ্র","Polite words win hearts."},
        {"Rude","অভদ্র","Never be rude to elders."},
        {"Beautiful","সুন্দর","Bangladesh is beautiful."},
        {"Morning","সকাল","Good morning, how are you?"},
        {"Evening","সন্ধ্যা","We play in the evening."},
        {"Night","রাত","Good night, sleep well."},
        {"River","নদী","The river flows to the sea."},
        {"Rain","বৃষ্টি","Rain makes the land green."},
        {"Sun","সূর্য","The sun rises in the east."},
        {"Moon","চাঁদ","The moon looks bright tonight."},
        {"Star","তারা","Stars shine at night."},
        {"Earth","পৃথিবী","Earth is our home."},
        {"Health","স্বাস্থ্য","Health is wealth."},
        {"Food","খাবার","Healthy food keeps us fit."},
        {"Water","পানি","Drink enough water daily."},
        {"House","বাড়ি","Our house is near the school."},
        {"Road","রাস্তা","This road goes to Dhaka."},
        {"City","শহর","Dhaka is a big city."},
        {"Country","দেশ","I love my country."},
        {"Language","ভাষা","English is a global language."},
        {"Question","প্রশ্ন","Ask a good question."},
        {"Answer","উত্তর","Give a clear answer."},
        {"Learn","শেখা","Learn something new daily."},
        {"Teach","শেখানো","Teach others what you know."},
        {"Speak","বলা","Speak slowly and clearly."},
        {"Listen","শোনা","Listen before you speak."},
        {"Write","লেখা","Write your ideas down."},
        {"Read","পড়া","Read every day."},
    };

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("nova_english", Context.MODE_PRIVATE);
    }

    public static int todayIndex() {
        Calendar c = Calendar.getInstance();
        int day = c.get(Calendar.YEAR) * 372 + c.get(Calendar.DAY_OF_YEAR);
        return Math.abs(day) % WORDS.length;
    }

    public static String dailyText(Context ctx) {
        int i = todayIndex();
        String[] w = WORDS[i];
        markLearned(ctx);
        return "🇬🇧 আজকের English শব্দ\n\n" + w[0] + " — " + w[1]
                + "\nউদাহরণ: " + w[2]
                + "\n\n" + progressText(ctx)
                + "\nQuiz খেলতে Menu → English → Quiz, বা বলো: english quiz";
    }

    public static void markLearned(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String today = todayKey();
        if (!today.equals(p.getString("last_day", ""))) {
            String yesterday = yesterdayKey();
            int streak = yesterday.equals(p.getString("last_day", ""))
                    ? p.getInt("streak", 0) + 1 : 1;
            p.edit().putString("last_day", today)
                    .putInt("streak", streak)
                    .putInt("days", p.getInt("days", 0) + 1).apply();
        }
    }

    public static String progressText(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return "শেখা দিন: " + p.getInt("days", 0)
                + " • Streak: " + p.getInt("streak", 0) + " দিন"
                + " • Quiz score: " + p.getInt("quiz_right", 0)
                + "/" + p.getInt("quiz_total", 0);
    }

    public static void recordQuiz(Context ctx, boolean right) {
        SharedPreferences p = prefs(ctx);
        p.edit().putInt("quiz_total", p.getInt("quiz_total", 0) + 1)
                .putInt("quiz_right", p.getInt("quiz_right", 0) + (right ? 1 : 0)).apply();
    }

    private static String todayKey() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) + "-" + c.get(Calendar.DAY_OF_YEAR);
    }

    private static String yesterdayKey() {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, -1);
        return c.get(Calendar.YEAR) + "-" + c.get(Calendar.DAY_OF_YEAR);
    }
}
