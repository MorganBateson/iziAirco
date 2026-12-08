package nl.iziairco;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.SystemClock;
import android.provider.Settings;

/** Short bundled UI effects, gated by the device's sound-effect and ringer settings. */
final class InteractionSounds {
    private final Context context;
    private final SoundPool pool;
    private final java.util.Set<Integer> ready = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private final int slide, lid, restore;
    private long lastSlide;
    private boolean closed;

    InteractionSounds(Context context) {
        this.context = context.getApplicationContext();
        pool = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        pool.setOnLoadCompleteListener((soundPool,id,status) -> { if (status == 0) ready.add(id); });
        slide = pool.load(context,R.raw.interaction_slide,1);
        lid = pool.load(context,R.raw.interaction_lid,1);
        restore = pool.load(context,R.raw.interaction_restore,1);
    }

    void slide() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastSlide < 140L) return;
        lastSlide = now;
        play(slide,.30f);
    }

    void lid() { play(lid,.42f); }
    void restore() { play(restore,.35f); }

    private void play(int sample, float volume) {
        if (closed || !ready.contains(sample)) return;
        try {
            AudioManager audio = context.getSystemService(AudioManager.class);
            if (audio == null || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
                    || Settings.System.getInt(context.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 0) != 1
                    || audio.getStreamVolume(AudioManager.STREAM_SYSTEM) == 0) return;
            pool.play(sample,volume,volume,1,0,1f);
        } catch (RuntimeException unavailable) {
            // Sound is optional; never interrupt local control or a drag action.
        }
    }

    void close() {
        if (!closed) {
            closed = true;
            pool.release();
            ready.clear();
        }
    }
}
