/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.android.launcher3.allapps.ActivityAllAppsContainerView;
import com.android.launcher3.allapps.BaseAllAppsAdapter;
import com.android.launcher3.allapps.BaseAllAppsAdapter.AdapterItem;
import com.loxy.parca.ParcaBolum;

import java.util.List;

/** Item 403.32 to 34: a worked out answer among the results of the app drawer, and Enter that opens the only one. */
public final class LoxyAnswerItem extends AdapterItem {

    private final LoxySearchAnswer mAnswer;

    private LoxyAnswerItem(LoxySearchAnswer answer) {
        super(BaseAllAppsAdapter.VIEW_TYPE_LOXY_ANSWER);
        mAnswer = answer;
    }

    /** The row for {@code query}, null when there is nothing to work out in it. */
    @Nullable
    public static LoxyAnswerItem of(String query) {
        LoxySearchAnswer answer = LoxySearchAnswer.of(query);
        return answer == null ? null : new LoxyAnswerItem(answer);
    }

    @Override
    public boolean isSameAs(AdapterItem other) {
        return other instanceof LoxyAnswerItem;
    }

    @Override
    public boolean isContentSame(AdapterItem other) {
        return other instanceof LoxyAnswerItem item && mAnswer.equals(item.mAnswer);
    }

    public static View createView(Context context) {
        ParcaBolum card = new ParcaBolum(context).ferah(true);
        card.addView(LoxySearchAnswer.row(context));
        card.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    public void bind(View view) {
        if (view instanceof ParcaBolum card && !card.satirlar().isEmpty()) mAnswer.show(card.satirlar().get(0));
    }

    /** Opens the one app that is left in the results the way a tap on it does; false when there are more, or none. */
    public static boolean openOnly(@Nullable ActivityAllAppsContainerView<?> apps) {
        if (apps == null || !apps.isSearching()) return false;
        List<AdapterItem> items = apps.getSearchResultList().getAdapterItems();
        int only = -1;
        for (int i = 0; i < items.size(); i++) {
            if (!BaseAllAppsAdapter.isIconViewType(items.get(i).viewType)) continue;
            if (only >= 0) return false;
            only = i;
        }
        if (only < 0) return false;
        RecyclerView.ViewHolder holder = apps.getSearchRecyclerView().findViewHolderForAdapterPosition(only);
        return holder != null && holder.itemView.performClick();
    }
}
