/*
 * Copyright (C) 2017 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.folder;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;

import java.util.Arrays;

/**
 * Animates a Folder preview item.
 */
class FolderPreviewItemAnim {

    private static final PreviewItemDrawingParams sTmpParams =
            new PreviewItemDrawingParams(0, 0, 0);

    private final ValueAnimator mAnimator;
    private final PreviewItemManager mItemManager;
    private final PreviewItemDrawingParams mParams;

    public final float[] finalState;

    /**
     * @param params layout params to animate
     * @param index0 original index of the item to be animated
     * @param items0 original number of items in the preview
     * @param index1 new index of the item to be animated
     * @param items1 new number of items in the preview
     * @param spring {stiffness, dampingRatio} of the way there
     * @param onCompleteRunnable runnable to execute upon animation completion
     */
    FolderPreviewItemAnim(PreviewItemManager itemManager,
            PreviewItemDrawingParams params, int index0, int items0, int index1, int items1,
            float[] spring, final Runnable onCompleteRunnable) {
        mItemManager = itemManager;
        mParams = params;
        mParams.index = index1;

        mItemManager.computePreviewItemDrawingParams(index1, items1, sTmpParams);
        finalState = new float[] {sTmpParams.scale, sTmpParams.transX, sTmpParams.transY};

        mItemManager.computePreviewItemDrawingParams(index0, items0, sTmpParams);
        float[] startState = new float[] {sTmpParams.scale, sTmpParams.transX, sTmpParams.transY};

        float[] now = new float[3];
        mAnimator = LoxyFolderSpring.progress(itemManager.getContext(), spring, p -> {
            for (int i = 0; i < now.length; i++) {
                now[i] = startState[i] + (finalState[i] - startState[i]) * p;
            }
            setParams(now);
        });
        mAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (onCompleteRunnable != null) {
                    onCompleteRunnable.run();
                }
                params.anim = null;
            }
        });
    }

    private void setParams(float[] values) {
        mParams.scale = values[0];
        mParams.transX = values[1];
        mParams.transY = values[2];
        mItemManager.onParamsChanged();
    }

    public void start() {
        mAnimator.start();
    }

    public void cancel() {
        mAnimator.cancel();
    }

    public boolean hasEqualFinalState(FolderPreviewItemAnim anim) {
        return Arrays.equals(finalState, anim.finalState);

    }
}
