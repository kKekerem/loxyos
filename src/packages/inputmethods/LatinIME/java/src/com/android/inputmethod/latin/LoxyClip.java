/*
 * Copyright (C) 2026 Loxy OS
 *
 * Licensed under the Apache License, Version 2.0
 */
// WSL-YER: loxy_is/LatinIME/java/src/com/android/inputmethod/latin/LoxyClip.java
package com.android.inputmethod.latin;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.TextUtils;

/**
 * Text that has just been copied (item 403, detail 79): it is offered above the keys until it is
 * pasted, until something is typed instead, or until it is a few minutes old.
 */
final class LoxyClip implements ClipboardManager.OnPrimaryClipChangedListener {
    private static final long FRESH_MS = 3 * 60_000L;
    /** Letters shown at most; the button shortens what does not fit. */
    private static final int SHOWN = 60;
    /** ClipDescription.EXTRA_IS_SENSITIVE: a password manager or the like says so. */
    private static final String SENSITIVE = "android.content.extra.IS_SENSITIVE";

    private final ClipboardManager mBoard;
    private final Runnable mNews;
    /** The copy that has been pasted or passed over. */
    private long mDone;
    private long mWhen;
    /** The clipboard has to be asked again: it changed, or the phone may have been locked since. */
    private boolean mAsk = true;
    private CharSequence mText;
    private boolean mSecret;

    LoxyClip(final Context context, final Runnable news) {
        mBoard = context.getSystemService(ClipboardManager.class);
        mNews = news;
        if (mBoard != null) mBoard.addPrimaryClipChangedListener(this);
    }

    void close() {
        if (mBoard != null) mBoard.removePrimaryClipChangedListener(this);
    }

    @Override
    public void onPrimaryClipChanged() {
        mAsk = true;
        mNews.run();
    }

    /** Writing starts in a field. A locked phone gives no copy away, so an old answer does not count. */
    void askAgain() {
        mAsk = true;
    }

    /** @return whether there is a new copy to offer */
    boolean ready() {
        if (mAsk) {
            mAsk = false;
            mText = null;
            final ClipDescription about = mBoard == null ? null : mBoard.getPrimaryClipDescription();
            if (about != null) {
                mWhen = about.getTimestamp();
                if (mWhen != mDone && fresh()) read(about);
            }
        }
        return mText != null && fresh();
    }

    private boolean fresh() {
        final long age = System.currentTimeMillis() - mWhen;
        return age >= 0 && age <= FRESH_MS;
    }

    private void read(final ClipDescription about) {
        mSecret = about.getExtras() != null && about.getExtras().getBoolean(SENSITIVE);
        if (!about.hasMimeType("text/*")) return;
        final ClipData clip = mBoard.getPrimaryClip();
        final CharSequence text = clip == null || clip.getItemCount() == 0 ? null
                : clip.getItemAt(0).getText();
        if (!TextUtils.isEmpty(text) && TextUtils.getTrimmedLength(text) > 0) mText = text;
    }

    CharSequence text() {
        return mText;
    }

    /** One line of it; a password stays dots. */
    String shown() {
        if (mSecret) return "••••••••";
        final String head = mText.subSequence(0, Math.min(mText.length(), 4 * SHOWN)).toString()
                .trim().replaceAll("\\s+", " ");
        return head.length() > SHOWN ? head.substring(0, SHOWN) : head;
    }

    boolean secret() {
        return mSecret;
    }

    void done() {
        mDone = mWhen;
        mText = null;
    }
}
