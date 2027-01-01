/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

#ifndef ANDROID_BOOTANIMATION_LOXY_UPDATE_SCENE_H
#define ANDROID_BOOTANIMATION_LOXY_UPDATE_SCENE_H

#include <deque>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "loxy_kaynak.h"
#include "loxy_sahne.h"

namespace android {

/**
 * Loxy 406.8: the last stage of an update. Recovery has written the new system and read it back; now, in the first start, the
 * apps are compiled for it. The same scene goes on here (loxy::Sahne of vendor/loxy/native/serit), and at its end the sign
 * comes up.
 *
 * What is shown is what the system says: the percentage from PackageManager (service.bootanim.progress), the app that is ready
 * from ART's own log, and below "for the curious" the whole log of Android and of the kernel under it.
 *
 * Before the first app is compiled, PackageManager (LoxyDexPlan) asks here which apps it shall be and says how much code that
 * is; it waits for the answer. The sign comes when the phone really is ready, not when the last app is.
 */
class LoxyUpdateScene {
public:
    /** True from the moment on at which the system has begun to prepare the apps after an update. */
    static bool isWanted();
    /** It has been shown: a later restart of the system is a restart and nothing more. */
    static void forget();

    LoxyUpdateScene(int width, int height);
    ~LoxyUpdateScene();

    /** Moves on to now and draws. [leaving]: the phone is ready and waits for the animation to end. */
    void step(bool leaving);
    /**
     * 0 while the scene stands, 1 once only what lies behind it is left. After the sign the scene grows towards the eye and
     * lets the lock screen through, which is drawn and waiting by then: there is no black in between and no second start.
     */
    float opening() const { return loxy::sinirla(mOpening.deger()); }
    /** True when nothing is left that should still be seen. */
    bool isDone() const { return mOpening.deger() > 0.985f; }

    int width() const { return mWidth; }
    int height() const { return mHeight; }
    const uint8_t* pixels() const { return mPixels.data(); }

private:
    struct Line {
        loxy::Sahne::Onem weight;
        double time; // seconds since the phone was switched on
        std::string words;
    };
    /** Shared with the thread that waits for the next line; it may outlive the scene. */
    struct Log {
        std::mutex lock;
        std::deque<Line> lines;
        bool stop = false;
    };

    static void readLog(std::shared_ptr<Log> log);
    void takeLines();
    void takeProgress();
    void takeQuestion();
    bool isSeen() const;

    const int mWidth, mHeight;
    const bool mTurkish, mUpdate;
    std::vector<uint8_t> mPixels;
    loxy::Sahne mScene;
    loxy::Dokunus mTouch;
    loxy::Sicaklik mTemperature;
    std::shared_ptr<Log> mLog;
    double mStart, mLast, mMeasured = 0., mLeaving = 0.;
    int mApps = 0, mReady = 0;
    enum class Question { NONE, ASKED, ANSWERED } mQuestion = Question::NONE;
    std::map<std::string, std::string> mNames; // what the apps are called, by package
    loxy::Yay mOpening{95.f, 1.f};
};

} // namespace android

#endif // ANDROID_BOOTANIMATION_LOXY_UPDATE_SCENE_H
