package com.yinlin.keys;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.SystemClock;
import java.io.IOException;
import java.util.HashMap;

/**
 * Short character voice cues for app and panel events (never for typing, which keeps the plain click).
 * A cue is assets/voice/NAME.ogg; a missing file means silence. One voice at a time, and silent when the
 * phone is on silent or vibrate.
 */
final class VoiceFx {
    static final String OPEN = "open", BUTTON = "button", PANEL = "panel", DONE = "done";
    private static final long GAP_MS = 1500;

    private final Context ctx;
    private final Prefs prefs;
    private final AudioManager audio;
    private final HashMap<String, Integer> ids = new HashMap<>();
    private SoundPool pool;
    private int stream;
    private long last = -GAP_MS;

    VoiceFx(Context c) {
        ctx = c.getApplicationContext();
        prefs = new Prefs(ctx);
        audio = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
    }

    @SuppressWarnings("deprecation")
    private SoundPool pool() {
        if (pool == null) {
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                pool = new SoundPool.Builder().setMaxStreams(1).setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
            } else {
                pool = new SoundPool(1, AudioManager.STREAM_MUSIC, 0);
            }
            pool.setOnLoadCompleteListener(new SoundPool.OnLoadCompleteListener() {
                @Override public void onLoadComplete(SoundPool p, int id, int status) {
                    if (status == 0) stream = p.play(id, 0.8f, 0.8f, 1, 0, 1f);
                }
            });
        }
        return pool;
    }

    void play(String name) {
        if (!prefs.voice() || audio == null || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
        long now = SystemClock.elapsedRealtime();
        if (now - last < GAP_MS) return;
        Integer id = ids.get(name);
        if (id == null) {
            // First use: load it; the listener plays it when ready.
            try (AssetFileDescriptor fd = ctx.getAssets().openFd("voice/" + name + ".ogg")) {
                ids.put(name, pool().load(fd, 1));
                last = now;
            } catch (IOException missing) {
                // No clip for this event.
            }
            return;
        }
        if (stream != 0) pool().stop(stream);
        stream = pool().play(id, 0.8f, 0.8f, 1, 0, 1f);
        last = now;
    }

    void release() {
        if (pool != null) pool.release();
        pool = null;
        ids.clear();
        stream = 0;
    }
}
