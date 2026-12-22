package com.yinlin.keys;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.SystemClock;
import java.io.IOException;
import java.util.HashSet;
import java.util.Random;

/**
 * Short character voice lines for app and panel touches (never for typing, which keeps the plain click).
 * Each touch plays a random clip from assets/voice, never the same one twice in a row. One voice at a time,
 * and silent when the phone is on silent or vibrate.
 */
final class VoiceFx {
    private static final String[] CLIPS = {"open", "button", "panel", "done"};
    private static final long GAP_MS = 200;

    private final Context ctx;
    private final Prefs prefs;
    private final AudioManager audio;
    private final Random random = new Random();
    private final int[] ids = new int[CLIPS.length];
    private final HashSet<Integer> ready = new HashSet<>();
    private SoundPool pool;
    private int stream;
    private int previous = -1;
    private int pending;
    private long last = -GAP_MS;

    VoiceFx(Context c) {
        ctx = c.getApplicationContext();
        prefs = new Prefs(ctx);
        audio = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
    }

    @SuppressWarnings("deprecation")
    private void load() {
        if (pool != null) return;
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            pool = new SoundPool.Builder().setMaxStreams(1).setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
        } else {
            pool = new SoundPool(1, AudioManager.STREAM_MUSIC, 0);
        }
        pool.setOnLoadCompleteListener(new SoundPool.OnLoadCompleteListener() {
            @Override public void onLoadComplete(SoundPool p, int id, int status) {
                if (status != 0) return;
                ready.add(id);
                if (id == pending) {
                    pending = 0;
                    stream = p.play(id, 0.8f, 0.8f, 1, 0, 1f);
                }
            }
        });
        for (int i = 0; i < CLIPS.length; i++) {
            try (AssetFileDescriptor fd = ctx.getAssets().openFd("voice/" + CLIPS[i] + ".ogg")) {
                ids[i] = pool.load(fd, 1);
            } catch (IOException missing) {
                ids[i] = 0;
            }
        }
    }

    void play() {
        if (!prefs.voice() || audio == null || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
        long now = SystemClock.elapsedRealtime();
        if (now - last < GAP_MS) return;
        last = now;
        load();
        int next = random.nextInt(previous < 0 ? CLIPS.length : CLIPS.length - 1);
        if (previous >= 0 && next >= previous) next++;
        previous = next;
        if (stream != 0) pool.stop(stream);
        stream = 0;
        if (ready.contains(ids[next])) {
            stream = pool.play(ids[next], 0.8f, 0.8f, 1, 0, 1f);
        } else {
            pending = ids[next];
        }
    }

    void release() {
        if (pool != null) pool.release();
        pool = null;
        ready.clear();
        stream = 0;
        pending = 0;
    }
}
