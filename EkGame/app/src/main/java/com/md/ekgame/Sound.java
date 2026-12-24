package com.md.ekgame;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** All sounds are synthesised PCM - no audio files. */
public final class Sound {
    private static final int SR = 22050;
    private AudioTrack coin, cash, whistle, hit, horn, win, pop, engine;
    public boolean muted;

    private static AudioTrack makeTrack(short[] pcm, boolean loop) {
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SR)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.length * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build();
        t.write(pcm, 0, pcm.length);
        if (loop) t.setLoopPoints(0, pcm.length, -1);
        return t;
    }

    private static short[] tone(double seconds, double f0, double f1, double vol, boolean square) {
        int n = (int) (SR * seconds);
        short[] pcm = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double f = f0 + (f1 - f0) * i / n;
            phase += 2 * Math.PI * f / SR;
            double v = square ? Math.signum(Math.sin(phase)) * 0.6 : Math.sin(phase);
            double env = 1.0 - (double) i / n;
            pcm[i] = (short) (v * vol * env * 32767);
        }
        return pcm;
    }

    private static short[] noise(double seconds, double vol) {
        int n = (int) (SR * seconds);
        short[] pcm = new short[n];
        long seed = 987654321L;
        double lp = 0;
        for (int i = 0; i < n; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            double w = ((seed >>> 33) & 0xFFFF) / 32768.0 - 1.0;
            lp += 0.25 * (w - lp);
            double env = 1.0 - (double) i / n;
            pcm[i] = (short) (lp * vol * env * env * 32767);
        }
        return pcm;
    }

    private static short[] melody(double[] freqs, double each, double vol) {
        int per = (int) (SR * each);
        short[] pcm = new short[per * freqs.length];
        for (int k = 0; k < freqs.length; k++) {
            double phase = 0;
            for (int i = 0; i < per; i++) {
                phase += 2 * Math.PI * freqs[k] / SR;
                double env = 1.0 - 0.6 * i / per;
                pcm[k * per + i] = (short) (Math.sin(phase) * vol * env * 32767);
            }
        }
        return pcm;
    }

    public Sound() {
        try {
            coin = makeTrack(melody(new double[]{1320, 1760}, 0.09, 0.5), false);
            cash = makeTrack(melody(new double[]{880, 1100, 1320, 1760}, 0.08, 0.5), false);
            whistle = makeTrack(tone(0.45, 2200, 2600, 0.35, true), false);
            hit = makeTrack(noise(0.18, 0.9), false);
            horn = makeTrack(tone(0.5, 370, 370, 0.55, true), false);
            win = makeTrack(melody(new double[]{523, 659, 784, 1047}, 0.14, 0.5), false);
            pop = makeTrack(tone(0.08, 600, 900, 0.4, false), false);
            engine = makeTrack(tone(0.6, 70, 70, 0.4, true), true);
        } catch (Exception ignored) { }
    }

    private void play(AudioTrack t) {
        if (muted || t == null) return;
        try { t.stop(); t.reloadStaticData(); t.play(); } catch (Exception ignored) { }
    }

    public void coin() { play(coin); }
    public void cash() { play(cash); }
    public void whistle() { play(whistle); }
    public void hit() { play(hit); }
    public void horn() { play(horn); }
    public void win() { play(win); }
    public void pop() { play(pop); }

    public void engineStart() {
        if (muted || engine == null) return;
        try { if (engine.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) engine.play(); }
        catch (Exception ignored) { }
    }

    public void engineStop() {
        try { if (engine != null) engine.pause(); } catch (Exception ignored) { }
    }

    public void release() {
        AudioTrack[] all = {coin, cash, whistle, hit, horn, win, pop, engine};
        for (AudioTrack t : all) { try { if (t != null) t.release(); } catch (Exception ignored) { } }
    }
}
