package com.md.bdxy1;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** All sounds are synthesised PCM - no audio files. */
public final class Sound {
    private static final int SR = 22050;
    private AudioTrack horn, coin, crash, win, engine;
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
        long seed = 1234567L;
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
            for (int i = 0; i < per; i++) {
                double env = 1.0 - 0.6 * i / per;
                pcm[k * per + i] = (short) (Math.sin(2 * Math.PI * freqs[k] * i / SR) * vol * env * 32767);
            }
        }
        return pcm;
    }

    public void init() {
        if (horn != null) return;
        try {
            horn = makeTrack(tone(0.45, 370, 370, 0.5, true), false);
            coin = makeTrack(melody(new double[]{1320, 1760}, 0.09, 0.45), false);
            crash = makeTrack(noise(0.4, 0.9), false);
            win = makeTrack(melody(new double[]{523, 659, 784, 1047}, 0.16, 0.5), false);
            // engine: low saw-ish loop, pitch scaled by playback rate
            int n = SR / 2;
            short[] eng = new short[n];
            for (int i = 0; i < n; i++) {
                double ph = 2 * Math.PI * 55.0 * i / SR;
                double v = Math.sin(ph) * 0.7 + Math.sin(ph * 2) * 0.3;
                eng[i] = (short) (v * 0.22 * 32767);
            }
            engine = makeTrack(eng, true);
        } catch (Exception e) {
            horn = coin = crash = win = engine = null;
        }
    }

    private void play(AudioTrack t) {
        if (muted || t == null) return;
        try {
            t.pause(); t.flush(); t.setPlaybackHeadPosition(0); t.play();
        } catch (Exception ignored) {}
    }

    public void horn() { play(horn); }
    public void coin() { play(coin); }
    public void crash() { play(crash); }
    public void win() { play(win); }

    /** speedFrac 0..1; call while driving, stopEngine() otherwise. */
    public void engine(float speedFrac, boolean on) {
        if (engine == null) return;
        try {
            if (muted || !on) {
                if (engine.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) engine.pause();
                return;
            }
            engine.setPlaybackRate((int) (SR * (0.7f + speedFrac * 1.5f)));
            if (engine.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) engine.play();
        } catch (Exception ignored) {}
    }

    public void release() {
        AudioTrack[] all = {horn, coin, crash, win, engine};
        for (AudioTrack t : all) {
            if (t != null) { try { t.stop(); t.release(); } catch (Exception ignored) {} }
        }
        horn = coin = crash = win = engine = null;
    }
}
