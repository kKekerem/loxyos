/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "BootAnimation"

#include "LoxyUpdateScene.h"

#include <android-base/file.h>
#include <android-base/parseint.h>
#include <android-base/properties.h>
#include <android-base/stringprintf.h>
#include <android-base/strings.h>
#include <log/log.h>
#include <log/log_read.h>
#include <log/logprint.h>
#include <time.h>

#include <algorithm>
#include <thread>

namespace android {

using android::base::GetIntProperty;
using android::base::GetProperty;
using android::base::StartsWith;
using android::base::StringPrintf;
using loxy::Sahne;

namespace {

// DexOptHelper: "guncelleme" after an update of the system, "hazirlik" when only the apps have to be prepared.
constexpr char KIND[] = "service.bootanim.loxy";
constexpr char PROGRESS[] = "service.bootanim.progress";
constexpr char LOOK[] = "persist.loxy.guncelleme.sahne";
// LoxyDexPlan: the question lies in a file, the answer goes into properties. Nothing else is writable from here.
constexpr char QUESTION_FILE[] = "/data/misc/loxy_derleme/soru";
constexpr char ASKED[] = "service.bootanim.loxy.soru";
constexpr char ANSWER[] = "service.bootanim.loxy.cevap";
constexpr char KEEP[] = "service.bootanim.loxy.kaydet";
constexpr char PICKED[] = "service.bootanim.loxy.secim.";
constexpr size_t PICKED_EACH = 320; // apps in one property, four in each digit
constexpr float APPS_SHARE = 0.92f; // of the last stage; the rest is the start of the phone itself
constexpr unsigned LINES_BEFORE = 4000; // of what was logged before the scene began

double now(clockid_t clock) {
    timespec t;
    clock_gettime(clock, &t);
    return static_cast<double>(t.tv_sec) + static_cast<double>(t.tv_nsec) / 1e9;
}

bool isTurkish() {
    const std::string locale = GetProperty("persist.sys.locale", "");
    return locale.empty() || StartsWith(locale, "tr");
}

} // namespace

bool LoxyUpdateScene::isWanted() {
    const std::string kind = GetProperty(KIND, "");
    // an update always ends with its sign, even when no app had to be compiled
    return kind == "guncelleme" || (kind == "hazirlik" && GetIntProperty(PROGRESS, 0) < 100);
}

void LoxyUpdateScene::forget() {
    android::base::SetProperty(KIND, "");
}

LoxyUpdateScene::LoxyUpdateScene(int width, int height)
      : mWidth(width),
        mHeight(height),
        mTurkish(isTurkish()),
        mUpdate(GetProperty(KIND, "") == "guncelleme"),
        mPixels(static_cast<size_t>(width) * static_cast<size_t>(height) * 4),
        mScene(width, height, loxy::Tuval::Sira::RGBX,
               Sahne::Ayar::oku(GetProperty(LOOK, "").c_str(), mTurkish)),
        mTouch(width, height),
        mLog(std::make_shared<Log>()),
        mStart(now(CLOCK_BOOTTIME)),
        mLast(mStart) {
    mScene.asama(2);
    mScene.is(mTurkish ? "Uygulamalara bakılıyor" : "Looking at the apps");
    std::thread(readLog, mLog).detach();
}

LoxyUpdateScene::~LoxyUpdateScene() {
    std::lock_guard<std::mutex> l(mLog->lock);
    mLog->stop = true;
}

void LoxyUpdateScene::readLog(std::shared_ptr<Log> log) {
    logger_list* list = android_logger_list_alloc(0, LINES_BEFORE, 0);
    if (list == nullptr) return;
    for (const log_id_t id : {LOG_ID_MAIN, LOG_ID_SYSTEM, LOG_ID_CRASH, LOG_ID_RADIO, LOG_ID_KERNEL}) {
        android_logger_open(list, id);
    }
    log_msg message;
    while (android_logger_list_read(list, &message) > 0) {
        AndroidLogEntry entry;
        if (android_log_processLogBuffer(&message.entry, &entry) != 0) continue;
        // the log counts in the time of day, the scene since the phone was switched on
        const double time = static_cast<double>(entry.tv_sec) +
                static_cast<double>(entry.tv_nsec) / 1e9 - now(CLOCK_REALTIME) + now(CLOCK_BOOTTIME);
        const Sahne::Onem weight = entry.priority >= ANDROID_LOG_ERROR ? Sahne::Onem::HATA
                : entry.priority == ANDROID_LOG_WARN                   ? Sahne::Onem::UYARI
                : entry.priority == ANDROID_LOG_INFO && message.id() != LOG_ID_KERNEL
                ? Sahne::Onem::DUZ
                : Sahne::Onem::AZ;
        const std::string tag(entry.tag, strnlen(entry.tag, entry.tagLen));
        const std::string words(entry.message, entry.messageLen);
        std::lock_guard<std::mutex> l(log->lock);
        if (log->stop) break;
        for (const std::string& line : android::base::Split(words, "\n")) {
            if (!line.empty()) {
                log->lines.push_back({weight, std::max(0., time), tag.empty() ? line : tag + ": " + line});
            }
        }
    }
    android_logger_list_free(list);
}

void LoxyUpdateScene::takeLines() {
    std::deque<Line> lines;
    {
        std::lock_guard<std::mutex> l(mLog->lock);
        // a flood is spread over some frames
        const size_t count = std::min<size_t>(mLog->lines.size(), 400);
        std::move(mLog->lines.begin(), mLog->lines.begin() + static_cast<ptrdiff_t>(count),
                  std::back_inserter(lines));
        mLog->lines.erase(mLog->lines.begin(), mLog->lines.begin() + static_cast<ptrdiff_t>(count));
    }
    for (const Line& line : lines) {
        mScene.gunluk(line.weight, loxy::zamanYaz(line.time, mTurkish), line.words);
        if (!StartsWith(line.words, "ArtService: ")) continue;
        // "Dexopting 96 packages with reason=…", then one "Dexopt result: [packageName = …]" for each of them
        int count;
        char name[256];
        if (sscanf(line.words.c_str(), "ArtService: Dexopting %d packages", &count) == 1) {
            mApps = count;
            mReady = 0;
        } else if (sscanf(line.words.c_str(), "ArtService: Dexopt result: [packageName = %255[^]]", name) == 1) {
            mReady++;
            mScene.vur();
            const auto known = mNames.find(name);
            const std::string called = known == mNames.end() ? name : known->second;
            mScene.is(mApps >= mReady ? StringPrintf("%s · %d / %d", called.c_str(), mReady, mApps) : called);
        }
    }
}

void LoxyUpdateScene::takeQuestion() {
    if (mQuestion == Question::NONE && GetProperty(ASKED, "") == "1") {
        std::string words;
        if (!android::base::ReadFileToString(QUESTION_FILE, &words)) {
            ALOGW("The question about the apps cannot be read");
            mQuestion = Question::ANSWERED;
            android::base::SetProperty(ANSWER, "gec");
            return;
        }
        loxy::DerlemeSorusu question;
        for (const std::string& line : android::base::Split(words, "\n")) {
            const std::vector<std::string> part = android::base::Split(line, "\t");
            if (part.size() == 6 && part[0] == "uygulama") {
                loxy::DerlemeSorusu::Uygulama app;
                android::base::ParseInt(part[2], &app.dex);
                android::base::ParseInt(part[3], &app.sonra);
                app.secili = part[4] == "1";
                app.ad = part[5];
                mNames[part[1]] = app.ad;
                question.uygulama.push_back(app);
            } else if (part.size() == 2 && part[0] == "secimli") {
                question.secimli = part[1] == "1";
            } else if (part.size() == 2 && part[0] == "kayitli") {
                question.kayitli = part[1] == "1";
            } else if (part.size() == 2 && part[0] == "bos") {
                android::base::ParseInt(part[1], &question.bos);
            } else if (part.size() == 2 && part[0] == "profil") {
                question.profil = part[1] == "ozel"
                        ? (mTurkish ? "Özel profil: yalnız seçtiklerin derlenir" : "Custom: only the apps you choose are compiled")
                        : part[1] == "tam"
                        ? (mTurkish ? "Tam profil: bütün kod önceden derlenir" : "Full: all code is compiled in advance")
                        : part[1] == "hizli"
                        ? (mTurkish ? "Hızlı profil: kod yalnız denetlenir" : "Fast: the code is only checked")
                        : (mTurkish ? "Dengeli profil: kullandığın kısımlar derlenir" : "Balanced: the parts you use are compiled");
            }
        }
        mScene.sor(question);
        mQuestion = Question::ASKED;
        android::base::SetProperty(ANSWER, "soruldu");
    }
    if (mQuestion != Question::ASKED || mScene.soru()->cevap() == loxy::Cevap::YOK) return;
    mQuestion = Question::ANSWERED;
    const loxy::Soru& question = *mScene.soru();
    if (question.cevap() == loxy::Cevap::BASLA) {
        for (size_t first = 0; first < question.sayi(); first += PICKED_EACH) {
            std::string digits;
            for (size_t i = first; i < std::min(question.sayi(), first + PICKED_EACH); i += 4) {
                int four = 0;
                for (size_t k = 0; k < 4 && i + k < question.sayi(); k++) four |= question.secili(i + k) ? 1 << k : 0;
                digits += "0123456789abcdef"[four];
            }
            android::base::SetProperty(PICKED + std::to_string(first / PICKED_EACH), digits);
        }
        android::base::SetProperty(KEEP, question.kaydet() ? "1" : "0");
    }
    // last: who waits for it reads the others right after
    android::base::SetProperty(ANSWER, question.cevap() == loxy::Cevap::BASLA ? "basla" : "gec");
}

void LoxyUpdateScene::takeProgress() {
    const int progress = GetIntProperty(PROGRESS, 0);
    mScene.oran(static_cast<float>(progress) / 100.f * APPS_SHARE);
    if (mLeaving > 0.) {
        mScene.oran(1.f);
        if (mUpdate) mScene.son(loxy::Son::OLDU);
    } else if (progress >= 100) {
        mScene.is(mTurkish ? "Telefon hazırlanıyor" : "Getting your phone ready");
    }

    const double time = now(CLOCK_BOOTTIME);
    if (time - mMeasured < 0.5) return;
    mMeasured = time;
    mScene.olcu(0, mTurkish ? "Uygulama" : "Apps",
                mApps > 0 ? StringPrintf("%d / %d", std::min(mReady, mApps), mApps) : "–");
    const double minutes = (time - mStart) / 60.;
    mScene.olcu(1, mTurkish ? "Dakikada" : "A minute",
                mReady > 1 ? StringPrintf("%d", static_cast<int>(mReady / std::max(0.05, minutes))) : "–");
    const float degrees = mTemperature.oku();
    mScene.olcu(2, mTurkish ? "İşlemci" : "Processor",
                degrees > 0.f ? StringPrintf("%.0f °C", degrees) : "–");
    const int seconds = static_cast<int>(time - mStart);
    mScene.olcu(3, mTurkish ? "Geçen" : "Elapsed", StringPrintf("%02d:%02d", seconds / 60, seconds % 60));
}

void LoxyUpdateScene::step(bool leaving) {
    const double time = now(CLOCK_BOOTTIME);
    if (leaving && mLeaving == 0.) mLeaving = time;
    takeLines();
    takeQuestion();
    takeProgress();
    mTouch.oku(&mScene);
    const float passed = static_cast<float>(time - mLast);
    mScene.adim(passed);
    mOpening.hedef(isSeen() ? 1.f : 0.f);
    mOpening.adim(std::min(passed, 0.05f));
    mLast = time;
    mScene.ciz(mPixels.data(), static_cast<size_t>(mWidth) * 4);
}

bool LoxyUpdateScene::isSeen() const {
    // the sign is seen to the end, but the phone never waits long for it
    return mLeaving > 0. && (!mUpdate || mScene.bitti() || mLast - mLeaving > 6.);
}

} // namespace android
