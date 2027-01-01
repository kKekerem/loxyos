/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.services;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.util.Log;

import com.loxy.common.LoxyKeys;

/**
 * A ringing phone listens to the hand (item 403.69, 403.70): turned over on its face it falls silent, and lifted from the
 * table it rings more quietly, because it has been heard. The accelerometer runs only while it rings.
 *
 * <p>The volume the user chose comes back when the ringing ends. It is written down before it is lowered: should this
 * process end in between, the next start brings it back.
 */
final class RingController {
    private static final String TAG = "LoxyRing";
    private static final String BEFORE = "ring_before";
    private static final String LOWERED = "ring_lowered";

    /** Flat on the table, in m/s² along the screen's axis. */
    private static final float FLAT = 8.3f;
    /** Turned this far from how it lay it is in a hand: the cosine of 18 degrees. */
    private static final float LIFTED = 0.95f;
    /** It has to lie on its face this long: a phone that is only swung past does not count. */
    private static final long FACE_DOWN_MS = 250L;
    /** The ring loses a step of its volume this often. */
    private static final long STEP_MS = 110L;
    private static final float QUIET = 0.4f;

    private final Context mContext;
    private final Handler mHandler;
    private final SensorManager mSensors;
    private final AudioManager mAudio;
    private final SharedPreferences mStore;

    private boolean mRinging;
    private boolean mSilenced;
    private boolean mLifted;
    /** The phone has been on its back or upright since it began to ring. */
    private boolean mWasUp;
    private long mDownSince;
    private final float[] mGravity = new float[3];
    private float[] mLay;
    private int mSamples;

    private final SensorEventListener mListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            if (mRinging) feel(e.values);
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
        }
    };

    private final class Calls extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        @Override
        public void onCallStateChanged(int state) {
            if (state == TelephonyManager.CALL_STATE_RINGING) begin();
            else end();
        }
    }

    RingController(Context context, Handler worker) {
        mContext = context;
        mHandler = worker;
        mSensors = context.getSystemService(SensorManager.class);
        mAudio = context.getSystemService(AudioManager.class);
        mStore = context.createDeviceProtectedStorageContext().getSharedPreferences("ring", Context.MODE_PRIVATE);
    }

    void start() {
        restore();
        if (mSensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null) return;
        mContext.getSystemService(TelephonyManager.class).registerTelephonyCallback(mHandler::post, new Calls());
    }

    private boolean on(String key) {
        return Settings.Secure.getInt(mContext.getContentResolver(), key, 1) == 1;
    }

    private void begin() {
        if (mRinging || !(on(LoxyKeys.RING_FLIP) || on(LoxyKeys.RING_LIFT))) return;
        mRinging = true;
        mSilenced = false;
        mLifted = false;
        mWasUp = false;
        mDownSince = 0L;
        mLay = null;
        mSamples = 0;
        mSensors.registerListener(mListener, mSensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), 40_000, mHandler);
    }

    private void end() {
        if (!mRinging) return;
        mRinging = false;
        mSensors.unregisterListener(mListener);
        mHandler.removeCallbacks(mStep);
        restore();
    }

    private void feel(float[] v) {
        float share = mSamples == 0 ? 1f : 0.35f;
        for (int i = 0; i < 3; i++) mGravity[i] += (v[i] - mGravity[i]) * share;
        if (++mSamples < 6) return;
        float z = mGravity[2];
        if (z > -4f) mWasUp = true;
        // on its face from the start is how it lay, not an answer
        if (mWasUp && !mSilenced && z < -FLAT) {
            long now = SystemClock.elapsedRealtime();
            if (mDownSince == 0L) mDownSince = now;
            if (now - mDownSince >= FACE_DOWN_MS && on(LoxyKeys.RING_FLIP)) {
                mSilenced = true;
                mContext.getSystemService(TelecomManager.class).silenceRinger();
            }
        } else {
            mDownSince = 0L;
        }
        if (mLay == null) {
            mLay = mGravity.clone();
            // in a hand or a pocket already: nothing to lift
            if (Math.abs(z) < FLAT) mLifted = true;
            return;
        }
        if (!mLifted && !mSilenced && alike(mLay, mGravity) < LIFTED) {
            mLifted = true;
            if (on(LoxyKeys.RING_LIFT)) quieten();
        }
    }

    private static float alike(float[] a, float[] b) {
        float dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        double size = Math.sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]) * (b[0] * b[0] + b[1] * b[1] + b[2] * b[2]));
        return size < 1e-3 ? 1f : (float) (dot / size);
    }

    private int mGoal;

    private final Runnable mStep = new Runnable() {
        @Override
        public void run() {
            int now = mAudio.getStreamVolume(AudioManager.STREAM_RING);
            if (!mRinging || now <= mGoal) return;
            mStore.edit().putInt(LOWERED, now - 1).commit();
            mAudio.setStreamVolume(AudioManager.STREAM_RING, now - 1, 0);
            mHandler.postDelayed(this, STEP_MS);
        }
    };

    private void quieten() {
        int now = mAudio.getStreamVolume(AudioManager.STREAM_RING);
        // never down to nothing: that would switch the phone to silent
        mGoal = Math.max(1, Math.round(now * QUIET));
        if (mAudio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL || now <= mGoal) return;
        mStore.edit().putInt(BEFORE, now).putInt(LOWERED, now).commit();
        mStep.run();
    }

    private void restore() {
        int before = mStore.getInt(BEFORE, -1);
        if (before < 0) return;
        try {
            // a volume the user changed meanwhile is the user's
            if (mAudio.getStreamVolume(AudioManager.STREAM_RING) == mStore.getInt(LOWERED, -1)) {
                mAudio.setStreamVolume(AudioManager.STREAM_RING, before, 0);
            }
        } catch (SecurityException e) {
            Log.w(TAG, "the ring stays quiet", e);
        }
        mStore.edit().clear().commit();
    }
}
