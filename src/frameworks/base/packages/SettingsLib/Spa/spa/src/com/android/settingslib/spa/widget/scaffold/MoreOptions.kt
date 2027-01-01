/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.settingslib.spa.widget.scaffold

import android.view.Gravity
import android.view.Menu
import android.view.View
import android.widget.PopupMenu
import androidx.appcompat.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Scope for the children of [MoreOptionsAction].
 */
abstract class MoreOptionsScope {
    abstract fun dismiss()

    /** Loxy (417.7): the system's menu the items stand in. */
    open val menu: Menu? = null

    /** One row of the system's menu; it draws nothing here and keeps the row's words and state up to date. */
    @Composable
    fun MenuItem(text: String, enabled: Boolean = true, onClick: () -> Unit) {
        val menu = menu ?: return
        val click by rememberUpdatedState(onClick)
        val item = remember(menu) {
            menu.add(text).setOnMenuItemClickListener {
                dismiss()
                click()
                true
            }
        }
        SideEffect {
            if (item.title != text) item.title = text
            if (item.isEnabled != enabled) item.isEnabled = enabled
        }
        DisposableEffect(item) { onDispose { item.isVisible = false } }
    }
}

@Composable
fun MoreOptionsAction(
    content: @Composable MoreOptionsScope.() -> Unit,
) {
    // not saved: a menu does not come back after the screen turns, its window would be gone
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val anchor = remember(context) { View(context) }
    Box {
        MoreOptionsActionButton { expanded = true }
        AndroidView(
            factory = { anchor },
            modifier = Modifier.align(Alignment.BottomEnd).size(1.dp),
        )
    }
    if (!expanded) return
    val popup = remember(anchor) { PopupMenu(context, anchor, Gravity.END) }
    val moreOptionsScope = remember(popup) {
        object : MoreOptionsScope() {
            override val menu: Menu = popup.menu

            override fun dismiss() = popup.dismiss()
        }
    }
    moreOptionsScope.content()
    // after the rows above have put themselves into the menu
    DisposableEffect(popup) {
        popup.setOnDismissListener { expanded = false }
        popup.show()
        onDispose {
            popup.setOnDismissListener(null)
            popup.dismiss()
        }
    }
}

@Composable
private fun MoreOptionsActionButton(onClick: () -> Unit) {
    IconButton(onClick) {
        Icon(
            imageVector = Icons.Outlined.MoreVert,
            contentDescription = stringResource(R.string.abc_action_menu_overflow_description),
        )
    }
}
